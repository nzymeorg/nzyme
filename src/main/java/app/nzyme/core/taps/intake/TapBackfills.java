package app.nzyme.core.taps.intake;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.rest.authentication.AuthenticatedTap;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/*
 * Keeps track of the time spans for which a tap delivered its reports late. Reports of a tap arrive in the order they
 * were built, so everything a tap recorded up to the newest late report is stored.
 */
public class TapBackfills {

    private static final int REOPEN_WITHIN_MINUTES = 60;

    // A report that is older than what its tap delivered before is out of order. Detectors go back this far for it.
    private static final int REOPEN_LOOKS_BACK_MINUTES = 60;

    private static final long WRITE_INTERVAL_MS = 2_000;
    private static final long CHECK_INTERVAL_MS = 30_000;

    private static final int ABANDONED_AFTER_MINUTES = 60;
    private static final int RETENTION_DAYS = 30;

    /*
     * For statements that judge rows by how old they are: true for rows of a tap that delivers its reports on
     * time. Of a tap that delivers late data, what it recorded after the row may not be stored yet.
     */
    public static final String NOT_CATCHING_UP = "tap_uuid NOT IN (SELECT late.tap_uuid FROM tap_backfills AS late " +
            "WHERE late.completed_at IS NULL)";

    // `latest` is the newest late report that was stored since the span was last written.
    private record Known(boolean open, long touchedAtMs, @Nullable DateTime latest) { }

    private final NzymeNode nzyme;
    private final DetectionReplay replay;

    // What this node last knew about each tap, so that a tap that is on time costs no statement per report.
    private final ConcurrentHashMap<UUID, Known> known = new ConcurrentHashMap<>();

    public TapBackfills(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.replay = new DetectionReplay(nzyme);
    }

    public DetectionReplay replay() {
        return replay;
    }

    public void reportStored(AuthenticatedTap tap, DateTime generatedAt, boolean late) {
        long nowMs = System.currentTimeMillis();
        Known state = known.get(tap.getUuid());

        if (late) {
            if (state != null && state.open() && nowMs - state.touchedAtMs() < WRITE_INTERVAL_MS) {
                ReportIntake.afterStored(() -> known.computeIfPresent(tap.getUuid(), (uuid, current) ->
                        current.open() ? new Known(true, current.touchedAtMs(), generatedAt) : current));
                return;
            }

            nzyme.getDatabase().useHandle(handle -> {
                /*
                 * A tap that is late again shortly after it had caught up continues the same span, with the
                 * detectors going on where they were. A tap on a bad link, or one that means harm, would otherwise
                 * leave a new span for every report.
                 */
                Optional<Long> reopened = handle.createQuery("UPDATE tap_backfills SET completed_at = NULL, " +
                                "data_from = LEAST(data_from, GREATEST(:generated_at, " +
                                "data_until - make_interval(mins => :looks_back))), " +
                                "data_until = GREATEST(data_until, :generated_at), last_report_at = NOW() " +
                                "WHERE id = (SELECT b.id FROM tap_backfills AS b WHERE b.tap_uuid = :tap_uuid " +
                                "AND b.completed_at > NOW() - make_interval(mins => :reopen_within) " +
                                "AND NOT EXISTS (SELECT 1 FROM tap_backfills AS o WHERE o.tap_uuid = :tap_uuid " +
                                "AND o.completed_at IS NULL) ORDER BY b.completed_at DESC LIMIT 1) RETURNING id")
                        .bind("tap_uuid", tap.getUuid())
                        .bind("generated_at", generatedAt)
                        .bind("reopen_within", REOPEN_WITHIN_MINUTES)
                        .bind("looks_back", REOPEN_LOOKS_BACK_MINUTES)
                        .mapTo(Long.class)
                        .findOne();

                if (reopened.isPresent()) {
                    handle.createUpdate("UPDATE tap_backfill_replays AS r SET finished_at = NULL, " +
                                    "replayed_until = LEAST(r.replayed_until, GREATEST(:generated_at, " +
                                    "b.data_until - make_interval(mins => :looks_back))) " +
                                    "FROM tap_backfills AS b WHERE b.id = r.backfill_id AND r.backfill_id = :backfill_id")
                            .bind("backfill_id", reopened.get())
                            .bind("generated_at", generatedAt)
                            .bind("looks_back", REOPEN_LOOKS_BACK_MINUTES)
                            .execute();
                    return;
                }

                handle.createUpdate("INSERT INTO tap_backfills(tap_uuid, organization_id, tenant_id, " +
                                    "data_from, data_until, started_at, last_report_at) VALUES(:tap_uuid, " +
                                    ":organization_id, :tenant_id, :generated_at, :generated_at, NOW(), NOW()) " +
                                    "ON CONFLICT (tap_uuid) WHERE completed_at IS NULL DO UPDATE SET " +
                                    "data_from = LEAST(tap_backfills.data_from, EXCLUDED.data_from), " +
                                    "data_until = GREATEST(tap_backfills.data_until, EXCLUDED.data_until), " +
                                    "last_report_at = NOW()")
                            .bind("tap_uuid", tap.getUuid())
                            .bind("organization_id", tap.getOrganizationId())
                            .bind("tenant_id", tap.getTenantId())
                            .bind("generated_at", generatedAt)
                            .execute();
            });

            // Not before the report is committed: one that fails is sent again and has to be noted then.
            ReportIntake.afterStored(() -> known.put(tap.getUuid(), new Known(true, nowMs, null)));
            return;
        }

        // Another node may have opened a backfill for this tap, so the answer is not kept for long.
        if (state != null && !state.open() && nowMs - state.touchedAtMs() < CHECK_INTERVAL_MS) {
            return;
        }

        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE tap_backfills SET completed_at = NOW(), " +
                                "data_until = GREATEST(data_until, :generated_at) " +
                                "WHERE tap_uuid = :tap_uuid AND completed_at IS NULL")
                        .bind("tap_uuid", tap.getUuid())
                        .bind("generated_at", generatedAt)
                        .execute()
        );

        ReportIntake.afterStored(() -> known.put(tap.getUuid(), new Known(false, nowMs, null)));
    }

    public void housekeeping() {
        nzyme.getDatabase().useHandle(handle -> {
            // Spans are not written with every report. Of a tap that stopped in between, the end is written here.
            for (Map.Entry<UUID, Known> tap : known.entrySet()) {
                if (tap.getValue().open() && tap.getValue().latest() != null) {
                    handle.createUpdate("UPDATE tap_backfills SET data_until = GREATEST(data_until, :latest) " +
                                    "WHERE tap_uuid = :tap_uuid AND completed_at IS NULL")
                            .bind("tap_uuid", tap.getKey())
                            .bind("latest", tap.getValue().latest())
                            .execute();
                }
            }

            // A tap that stopped delivering in the middle of its backlog, or was deleted.
            handle.createUpdate("UPDATE tap_backfills SET completed_at = NOW() WHERE completed_at IS NULL " +
                            "AND (last_report_at < NOW() - make_interval(mins => :abandoned_after) " +
                            "OR tap_uuid NOT IN (SELECT uuid FROM taps WHERE deleted = false))")
                    .bind("abandoned_after", ABANDONED_AFTER_MINUTES)
                    .execute();

            handle.createUpdate("DELETE FROM tap_backfills WHERE completed_at < NOW() - make_interval(days => :days)")
                    .bind("days", RETENTION_DAYS)
                    .execute();
        });

        known.clear();
    }

}
