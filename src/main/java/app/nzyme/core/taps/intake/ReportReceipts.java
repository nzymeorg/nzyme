package app.nzyme.core.taps.intake;

import app.nzyme.core.NzymeNode;
import org.jdbi.v3.core.Handle;

import java.util.UUID;

/*
 * Which reports of a tap were stored already. A tap sends a report again when it did not get the answer to it, and
 * after a crash it sends the reports again that it had not yet noted down as delivered.
 */
public class ReportReceipts {

    // A tap resends what it delivered since it last wrote its position to disk, which is a few hundred reports.
    public static final int KEPT_PER_TAP = 2000;

    private final NzymeNode nzyme;

    public ReportReceipts(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    /*
     * All three within the transaction that stores the report, so that a report and its receipt exist together or
     * not at all. The lock keeps a second attempt out while the first is still being stored, and is gone with the
     * transaction, however that ends.
     */
    public boolean tryLock(Handle handle, UUID tapUuid, UUID reportId) {
        return handle.createQuery("SELECT pg_try_advisory_xact_lock(hashtextextended(:key, 0))")
                .bind("key", "tap_report:" + tapUuid + ":" + reportId)
                .mapTo(Boolean.class)
                .one();
    }

    public boolean isStored(Handle handle, UUID tapUuid, UUID reportId) {
        return handle.createQuery("SELECT EXISTS (SELECT 1 FROM tap_report_receipts " +
                        "WHERE tap_uuid = :tap_uuid AND report_id = :report_id AND stored = true)")
                .bind("tap_uuid", tapUuid)
                .bind("report_id", reportId)
                .mapTo(Boolean.class)
                .one();
    }

    public void markStored(Handle handle, UUID tapUuid, UUID reportId) {
        handle.createUpdate("INSERT INTO tap_report_receipts(tap_uuid, report_id, stored, created_at) " +
                        "VALUES(:tap_uuid, :report_id, true, NOW()) " +
                        "ON CONFLICT (tap_uuid, report_id) DO UPDATE SET stored = true, created_at = NOW()")
                .bind("tap_uuid", tapUuid)
                .bind("report_id", reportId)
                .execute();
    }

    public void prune() {
        nzyme.getDatabase().useHandle(handle -> {
            handle.createUpdate("DELETE FROM tap_report_receipts WHERE id IN (SELECT id FROM (" +
                            "SELECT id, ROW_NUMBER() OVER (PARTITION BY tap_uuid ORDER BY id DESC) AS position " +
                            "FROM tap_report_receipts) AS ranked WHERE position > :kept)")
                    .bind("kept", KEPT_PER_TAP)
                    .execute();

            // No report this old is accepted, so no receipt this old is asked for.
            handle.createUpdate("DELETE FROM tap_report_receipts " +
                            "WHERE created_at < NOW() - make_interval(days => :days)")
                    .bind("days", (int) ReportIntake.MAX_REPORT_AGE.getStandardDays() + 1)
                    .execute();
        });
    }

}
