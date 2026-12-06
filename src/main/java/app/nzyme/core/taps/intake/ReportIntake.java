package app.nzyme.core.taps.intake;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.detection.alerts.ObservationTime;
import app.nzyme.core.rest.authentication.AuthenticatedTap;
import com.codahale.metrics.Meter;
import app.nzyme.core.util.MetricNames;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;
import org.joda.time.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadLocalRandom;

/*
 * Every table report of a tap passes through here. A tap that could not reach a node keeps its reports and delivers
 * them later, oldest first, so a report can be hours old and can arrive twice.
 */
public class ReportIntake {

    public static final String REPORT_ID_HEADER = "X-Nzyme-Report-Id";
    public static final String GENERATED_AT_HEADER = "X-Nzyme-Report-Generated-At";

    // Milliseconds since the report was built, measured by the tap. Preferred over the time the tap states: the
    // clock of a tap can be wrong by days, the time that passed on it is not.
    public static final String AGE_HEADER = "X-Nzyme-Report-Age";

    private static final Logger LOG = LogManager.getLogger(ReportIntake.class);

    private static final ThreadLocal<List<Runnable>> AFTER_STORED = new ThreadLocal<>();

    // A report that is older than this when it arrives comes out of the journal of a tap.
    public static final Duration LATE_AFTER = Duration.standardSeconds(30);
    public static final Duration MAX_REPORT_AGE = Duration.standardDays(30);

    public enum Verdict {
        STORED,
        STORED_BEFORE,
        BUSY,
        TOO_OLD,
        INVALID
    }

    @FunctionalInterface
    public interface Store {
        void store(DateTime generatedAt);
    }

    private final NzymeNode nzyme;
    private final ReportReceipts receipts;
    private final TapBackfills backfills;

    // Late reports of many taps arrive together when a node comes back. They only get part of the database.
    private final Semaphore lateReports;

    // A tap delivers one report at a time. More than one late report of the same tap at once is not a tap, and
    // would take the room of the others.
    private final Set<UUID> tapsWithLateReport = ConcurrentHashMap.newKeySet();

    private final Meter lateMeter;
    private final Meter repeatedMeter;
    private final Meter deferredMeter;

    public ReportIntake(NzymeNode nzyme, TapBackfills backfills) {
        this.nzyme = nzyme;
        this.receipts = new ReportReceipts(nzyme);
        this.backfills = backfills;
        this.lateReports = new Semaphore(Math.max(2, nzyme.getConfiguration().performance().databasePoolSize() / 2));

        this.lateMeter = nzyme.getMetrics().meter(MetricNames.TAP_REPORTS_LATE);
        this.repeatedMeter = nzyme.getMetrics().meter(MetricNames.TAP_REPORTS_REPEATED);
        this.deferredMeter = nzyme.getMetrics().meter(MetricNames.TAP_REPORTS_DEFERRED);
    }

    // Spread out, so that the taps that were turned away do not come back together.
    public static int retryAfterSeconds() {
        return ThreadLocalRandom.current().nextInt(1, 4);
    }

    public boolean hasRoomForLateReports() {
        return lateReports.availablePermits() > 0;
    }

    public static boolean isLate(DateTime generatedAt, DateTime now) {
        return generatedAt.isBefore(now.minus(LATE_AFTER));
    }

    /*
     * Whatever must only happen for a report that was stored, like raising an alert: run after the report and its
     * receipt are committed, outside of the transaction and its locks. Run at once if no report is being stored.
     */
    public static void afterStored(Runnable work) {
        List<Runnable> queue = AFTER_STORED.get();

        if (queue == null) {
            work.run();
        } else {
            queue.add(work);
        }
    }

    // Throws IllegalArgumentException for headers that are not what a tap sends.
    @Nullable
    public static DateTime parseGeneratedAt(@Nullable String generatedAtHeader, @Nullable String ageHeader, DateTime now) {
        if (ageHeader != null) {
            long age = Long.parseLong(ageHeader.trim());
            if (age < 0) {
                throw new IllegalArgumentException("Negative report age.");
            }

            // More than any report may be old. Kept from overflowing.
            return now.minus(Math.min(age, MAX_REPORT_AGE.getMillis() * 2));
        }

        return generatedAtHeader == null ? null : new DateTime(Long.parseLong(generatedAtHeader.trim()));
    }

    public Verdict accept(AuthenticatedTap tap,
                          @Nullable String reportIdHeader,
                          @Nullable String generatedAtHeader,
                          @Nullable String ageHeader,
                          Store store) {
        DateTime now = DateTime.now();

        UUID reportId;
        DateTime stated;
        try {
            reportId = reportIdHeader == null ? null : UUID.fromString(reportIdHeader.trim());
            stated = parseGeneratedAt(generatedAtHeader, ageHeader, now);
        } catch (IllegalArgumentException e) {
            return Verdict.INVALID;
        }

        // The clock of a tap can be ahead. Nothing was recorded in the future.
        DateTime generatedAt = stated == null || stated.isAfter(now) ? now : stated;

        if (generatedAt.isBefore(now.minus(MAX_REPORT_AGE))) {
            return Verdict.TOO_OLD;
        }

        boolean late = isLate(generatedAt, now);
        if (late) {
            if (!tapsWithLateReport.add(tap.getUuid())) {
                deferredMeter.mark();
                return Verdict.BUSY;
            }

            if (!lateReports.tryAcquire()) {
                tapsWithLateReport.remove(tap.getUuid());
                deferredMeter.mark();
                return Verdict.BUSY;
            }

            lateMeter.mark();
        }

        List<Runnable> afterwards = new ArrayList<>();
        AFTER_STORED.set(afterwards);

        Verdict verdict;
        try {
            /*
             * One transaction for the report, its receipt and the note of what arrived late. The tables join it:
             * a handle that is open on a thread is the one every database call on that thread gets.
             */
            verdict = nzyme.getDatabase().inTransaction(handle -> {
                if (reportId != null) {
                    if (!receipts.tryLock(handle, tap.getUuid(), reportId)) {
                        return Verdict.BUSY;
                    }

                    if (receipts.isStored(handle, tap.getUuid(), reportId)) {
                        return Verdict.STORED_BEFORE;
                    }
                }

                ObservationTime.runAt(generatedAt, () -> store.store(generatedAt));

                // Fails if a statement failed and its error was caught somewhere. Such a transaction commits
                // nothing and says nothing, and the tap would be told that its report was stored.
                handle.execute("SELECT 1");

                if (reportId != null) {
                    receipts.markStored(handle, tap.getUuid(), reportId);
                }

                backfills.reportStored(tap, generatedAt, late);

                return Verdict.STORED;
            });
        } finally {
            AFTER_STORED.remove();

            if (late) {
                lateReports.release();
                tapsWithLateReport.remove(tap.getUuid());
            }
        }

        switch (verdict) {
            case STORED_BEFORE -> repeatedMeter.mark();
            case BUSY -> deferredMeter.mark();
            case STORED -> {
                // The report is stored whatever happens here. A failure must not make the tap send it again.
                for (Runnable work : afterwards) {
                    try {
                        ObservationTime.runAt(generatedAt, work);
                    } catch (Exception e) {
                        LOG.error("Could not finish work that follows a stored report of tap [{}].", tap.getUuid(), e);
                    }
                }
            }
            default -> { }
        }

        return verdict;
    }

    public ReportReceipts receipts() {
        return receipts;
    }

}
