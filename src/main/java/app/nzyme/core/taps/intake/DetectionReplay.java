package app.nzyme.core.taps.intake;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.detection.alerts.ObservationTime;
import com.google.common.collect.Lists;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.joda.time.DateTime;
import org.joda.time.Duration;

import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/*
 * Detectors look at the time before now. Data that a tap delivers late was recorded before that and would never be
 * looked at. Each detector therefore also goes over the time spans that were delivered late, and notes here how far
 * it got.
 */
public class DetectionReplay {

    // Reports of one cycle of a tap arrive one after another. What was recorded this long before the newest stored
    // report is complete.
    public static final Duration SETTLE = Duration.standardSeconds(30);

    // Older data is stored but not searched for detections any more.
    public static final Duration HORIZON = Duration.standardDays(7);

    private static final int MAX_PENDING = 500;

    public record Span(long backfillId, UUID tapUuid, DateTime from, DateTime until, boolean delivered, boolean started) {

        /*
         * For detectors that keep a position in the data: a tap was part of the run over current data until its
         * first late report arrived, and that run was only at `liveUntil` then. Without this, what the tap recorded
         * between the two would be read by neither.
         */
        public DateTime fromOrLivePosition(@Nullable DateTime liveUntil) {
            return !started && liveUntil != null && liveUntil.isBefore(from) ? liveUntil : from;
        }

        // Everything up to here is stored and can be evaluated.
        public DateTime evaluableUntil() {
            return delivered ? until : until.minus(SETTLE);
        }

    }

    /*
     * Shared by all tenants of one run of a detector, because the detectors of all tenants run one after another on
     * the same thread and must leave room for the next run.
     */
    public static class Budget {

        private final String owner;
        private final long deadlineMs;

        private Boolean hasTurn;
        private boolean passed;

        private Budget(String owner, Duration duration) {
            this.owner = owner;
            this.deadlineMs = System.currentTimeMillis() + duration.getMillis();
        }

        public static Budget of(Object thread) {
            return new Budget(thread.getClass().getSimpleName(), BUDGET_PER_RUN);
        }

        // For work on late data that is no detection and can wait longer than one.
        public static Budget of(Object thread, Duration duration) {
            return new Budget(thread.getClass().getSimpleName(), duration);
        }

        public boolean isUsedUp() {
            return System.currentTimeMillis() >= deadlineMs;
        }

        private long remainingMs() {
            return Math.max(0, deadlineMs - System.currentTimeMillis());
        }

        private boolean hasTurn(int freePasses) {
            if (hasTurn == null) {
                hasTurn = TURNS.mayGo(owner, freePasses, System.currentTimeMillis());
                if (!hasTurn) {
                    TURNS.turnedAway(owner, System.currentTimeMillis());
                }
            }

            return hasTurn;
        }

        private void gotPass(boolean got) {
            if (got && !passed) {
                passed = true;
                TURNS.passed(owner, System.currentTimeMillis());
            } else if (!got && !passed) {
                TURNS.turnedAway(owner, System.currentTimeMillis());
            }
        }

    }

    private static final ReplayTurns TURNS = new ReplayTurns();

    // A tenant with a lot of late data must not leave the others of a run without any time.
    private static final long SMALLEST_SHARE_MS = 2_000;

    // What all tenants together get per run of a detector thread.
    public static final Duration BUDGET_PER_RUN = Duration.standardSeconds(20);

    private static final Logger LOG = LogManager.getLogger(DetectionReplay.class);

    private final NzymeNode nzyme;

    public DetectionReplay(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    /*
     * For statements that give up on rows that are too old: true for a row that a tap delivered late and that a
     * detector has not gone over yet. Needs :replay_detector and :replay_horizon bound.
     */
    public static String awaitsReplay(String tapColumn, String timeColumn) {
        return "EXISTS (SELECT 1 FROM tap_backfills AS late WHERE late.tap_uuid = " + tapColumn + " " +
                "AND " + timeColumn + " >= late.data_from AND " + timeColumn + " <= late.data_until " +
                "AND (late.completed_at IS NULL OR late.completed_at > :replay_horizon) " +
                "AND NOT EXISTS (SELECT 1 FROM tap_backfill_replays AS replayed WHERE replayed.backfill_id = late.id " +
                "AND replayed.detector = :replay_detector AND replayed.finished_at IS NOT NULL))";
    }

    // Starts with another tenant every time, so that the budget does not always go to the same tenants.
    public static <T> List<T> inTurn(List<T> tenants) {
        if (tenants.isEmpty()) {
            return tenants;
        }

        List<T> rotated = Lists.newArrayList(tenants);
        Collections.rotate(rotated, ThreadLocalRandom.current().nextInt(tenants.size()));

        return rotated;
    }

    // Half of what a detector looks back at, so that no moment falls between two evaluations.
    public static Duration stepOf(int windowMinutes) {
        return Duration.standardSeconds(Math.max(60, windowMinutes * 30L));
    }

    public List<Span> pending(String detector, UUID organizationId, UUID tenantId) {
        DateTime horizon = DateTime.now().minus(HORIZON);

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT b.id, b.tap_uuid, b.data_until, b.completed_at IS NOT NULL AS delivered, " +
                                "r.replayed_until IS NOT NULL AS started, " +
                                "GREATEST(COALESCE(r.replayed_until, b.data_from), :horizon) AS data_from " +
                                "FROM tap_backfills AS b LEFT JOIN tap_backfill_replays AS r " +
                                "ON r.backfill_id = b.id AND r.detector = :detector " +
                                "WHERE b.organization_id = :organization_id AND b.tenant_id = :tenant_id " +
                                "AND r.finished_at IS NULL AND (b.completed_at IS NULL OR b.completed_at > :horizon) " +
                                "ORDER BY b.data_from LIMIT :limit")
                        .bind("detector", detector)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("horizon", horizon)
                        .bind("limit", MAX_PENDING)
                        .map((rs, ctx) -> new Span(
                                rs.getLong("id"),
                                UUID.fromString(rs.getString("tap_uuid")),
                                new DateTime(rs.getTimestamp("data_from")),
                                new DateTime(rs.getTimestamp("data_until")),
                                rs.getBoolean("delivered"),
                                rs.getBoolean("started")
                        ))
                        .list()
        );
    }

    // Not from `pending`, which is cut off at a number of spans.
    public Set<UUID> tapsInReplay(String detector, UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT DISTINCT b.tap_uuid FROM tap_backfills AS b " +
                                "LEFT JOIN tap_backfill_replays AS r ON r.backfill_id = b.id AND r.detector = :detector " +
                                "WHERE b.organization_id = :organization_id AND b.tenant_id = :tenant_id " +
                                "AND r.finished_at IS NULL AND (b.completed_at IS NULL OR b.completed_at > :horizon)")
                        .bind("detector", detector)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("horizon", DateTime.now().minus(HORIZON))
                        .mapTo(UUID.class)
                        .collect(Collectors.toSet())
        );
    }

    private int tenantsWithPending(String detector) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM (SELECT DISTINCT b.organization_id, b.tenant_id " +
                                "FROM tap_backfills AS b LEFT JOIN tap_backfill_replays AS r " +
                                "ON r.backfill_id = b.id AND r.detector = :detector WHERE r.finished_at IS NULL " +
                                "AND (b.completed_at IS NULL OR b.completed_at > :horizon)) AS tenants")
                        .bind("detector", detector)
                        .bind("horizon", DateTime.now().minus(HORIZON))
                        .mapTo(Integer.class)
                        .one()
        );
    }

    public void advance(String detector, long backfillId, DateTime replayedUntil) {
        nzyme.getDatabase().useHandle(handle -> write(handle, detector, backfillId, replayedUntil, false));
    }

    public void finish(String detector, long backfillId, DateTime replayedUntil) {
        nzyme.getDatabase().useHandle(handle -> write(handle, detector, backfillId, replayedUntil, true));
    }

    // For detectors that count what they read: the position is written with what was counted, or not at all.
    public void advance(Handle handle, String detector, long backfillId, DateTime replayedUntil) {
        write(handle, detector, backfillId, replayedUntil, false);
    }

    public void finish(Handle handle, String detector, long backfillId, DateTime replayedUntil) {
        write(handle, detector, backfillId, replayedUntil, true);
    }

    private void write(Handle handle, String detector, long backfillId, DateTime replayedUntil, boolean finished) {
        handle.createUpdate("INSERT INTO tap_backfill_replays(backfill_id, detector, replayed_until, " +
                        "finished_at) VALUES(:backfill_id, :detector, :replayed_until, " +
                        "CASE WHEN :finished THEN NOW() END) ON CONFLICT (backfill_id, detector) DO UPDATE " +
                        "SET replayed_until = GREATEST(tap_backfill_replays.replayed_until, " +
                        "EXCLUDED.replayed_until), " +
                        "finished_at = COALESCE(tap_backfill_replays.finished_at, EXCLUDED.finished_at)")
                .bind("backfill_id", backfillId)
                .bind("detector", detector)
                .bind("replayed_until", replayedUntil)
                .bind("finished", finished)
                .execute();
    }

    // For a detector that is switched off: late data of that time is not searched when it is switched on later.
    public void skip(String detector, UUID organizationId, UUID tenantId) {
        for (Span span : pending(detector, organizationId, tenantId)) {
            if (span.delivered()) {
                finish(detector, span.backfillId(), span.until());
            }
        }
    }

    private static final Semaphore PASSES = new Semaphore(2);

    /*
     * For detectors that look at a window of time before a moment: calls the detector for moments that step through
     * the late spans, oldest first. The detector answers whether it ran. It did not if another node held its lock.
     */
    public void replayWindows(String detector,
                              UUID organizationId,
                              UUID tenantId,
                              Supplier<Duration> step,
                              Budget budget,
                              Function<DateTime, Boolean> evaluateAt) {
        if (budget.isUsedUp() || pending(detector, organizationId, tenantId).isEmpty()) {
            return;
        }

        // The threads that run detectors also keep the node alive in its cluster. Not all of them go over late data
        // at the same time.
        if (!budget.hasTurn(PASSES.availablePermits())) {
            return;
        }

        boolean pass = PASSES.tryAcquire();
        budget.gotPass(pass);
        if (!pass) {
            return;
        }

        try {
            long share = Math.max(SMALLEST_SHARE_MS, budget.remainingMs() / Math.max(1, tenantsWithPending(detector)));
            long shareEndsMs = System.currentTimeMillis() + share;

            /*
             * The lock is held for the whole pass, so that the nodes of a cluster do not go over the same time one
             * after another. It is a lock of the session and not of a transaction: within one transaction, the
             * first statement that fails would fail every moment after it and the note of how far the pass came.
             */
            String key = "detection_replay:" + detector + ":" + organizationId + ":" + tenantId;

            nzyme.getDatabase().useHandle(lock -> {
                boolean locked = lock.createQuery("SELECT pg_try_advisory_lock(hashtext(:key))")
                        .bind("key", key)
                        .mapTo(Boolean.class)
                        .one();

                if (!locked) {
                    return;
                }

                try {
                    replayLocked(detector, organizationId, tenantId, step.get(), budget, shareEndsMs, evaluateAt);
                } finally {
                    lock.createQuery("SELECT pg_advisory_unlock(hashtext(:key))").bind("key", key).mapTo(Boolean.class).one();
                }
            });
        } finally {
            PASSES.release();
        }
    }

    private void replayLocked(String detector,
                              UUID organizationId,
                              UUID tenantId,
                              Duration step,
                              Budget budget,
                              long shareEndsMs,
                              Function<DateTime, Boolean> evaluateAt) {
        List<Span> spans = Lists.newArrayList(pending(detector, organizationId, tenantId));
        spans.sort(Comparator.comparing(Span::from));

        for (Range range : merge(spans)) {
            DateTime reached = range.from;
            boolean interrupted = false;

            while (reached.isBefore(range.until)) {
                if (budget.isUsedUp() || System.currentTimeMillis() >= shareEndsMs) {
                    interrupted = true;
                    break;
                }

                DateTime moment = reached.plus(step).isAfter(range.until) ? range.until : reached.plus(step);
                Boolean[] ran = new Boolean[]{false};
                try {
                    ObservationTime.runAt(moment, reached, () -> ran[0] = evaluateAt.apply(moment));
                } catch (Exception e) {
                    if (StorageErrors.willPass(e)) {
                        LOG.warn("Detector [{}] could not go over late data of tenant [{}/{}] at [{}]. Trying " +
                                "again with the next run.", detector, organizationId, tenantId, moment, e);
                    } else {
                        /*
                         * Moved past, or the same moment would fail in every run and nothing after it would be
                         * reached. One moment a run: a detector that fails on every moment must not declare a
                         * week of late data as looked at within a second.
                         */
                        LOG.error("Detector [{}] failed on late data of tenant [{}/{}] at [{}]. Skipping that time.",
                                detector, organizationId, tenantId, moment, e);
                        reached = moment;
                    }

                    interrupted = true;
                    break;
                }

                if (!ran[0]) {
                    interrupted = true;
                    break;
                }

                reached = moment;
            }

            for (Span span : range.spans) {
                DateTime evaluable = span.evaluableUntil();
                DateTime replayedUntil = reached.isBefore(evaluable) ? reached : evaluable;

                if (span.delivered() && !replayedUntil.isBefore(evaluable)) {
                    finish(detector, span.backfillId(), replayedUntil);
                } else if (replayedUntil.isAfter(span.from())) {
                    advance(detector, span.backfillId(), replayedUntil);
                }
            }

            if (interrupted) {
                return;
            }
        }
    }

    private static class Range {

        private final DateTime from;
        private DateTime until;
        private final List<Span> spans = Lists.newArrayList();

        private Range(DateTime from, DateTime until) {
            this.from = from;
            this.until = until;
        }

    }

    // Spans of several taps of a tenant usually cover the same outage. Each moment is evaluated once for all of them.
    private static List<Range> merge(List<Span> spans) {
        List<Range> ranges = Lists.newArrayList();

        for (Span span : spans) {
            DateTime until = span.evaluableUntil();
            Range last = ranges.isEmpty() ? null : ranges.get(ranges.size() - 1);

            if (last != null && !span.from().isAfter(last.until)) {
                if (until.isAfter(last.until)) {
                    last.until = until;
                }
                last.spans.add(span);
            } else {
                Range range = new Range(span.from(), until.isBefore(span.from()) ? span.from() : until);
                range.spans.add(span);
                ranges.add(range);
            }
        }

        return ranges;
    }

}
