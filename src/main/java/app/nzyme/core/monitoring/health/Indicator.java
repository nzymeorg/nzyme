package app.nzyme.core.monitoring.health;

import org.joda.time.DateTime;
import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public abstract class Indicator {

    /*
     * Returned by an indicator that cannot judge the cluster from this node right now, for example because this
     * node has not collected enough samples since it started. The stored status stays untouched instead of
     * flapping to UNAVAILABLE on every node restart.
     */
    public static final IndicatorStatus NO_RESULT = IndicatorStatus.create(
            "", "", new DateTime(0), IndicatorStatusLevel.UNAVAILABLE, false);

    private static final Logger LOG = LogManager.getLogger(Indicator.class);

    public interface Interruptions {
        long secondsSince(DateTime since);
    }

    private volatile DateTime monitoringSince = new DateTime(0);
    private volatile Interruptions interruptions = since -> 0;

    public IndicatorStatus run(DateTime monitoringSince, DateTime nodeRunningSince, Interruptions interruptions) {
        this.monitoringSince = monitoringSince;
        this.interruptions = interruptions;

        int settle = settleMinutes();
        if (settle > 0 && (!monitoredFor(settle) || nodeRunningSince.isAfter(DateTime.now().minusMinutes(settle)))) {
            return NO_RESULT;
        }

        LOG.debug("Running health check indicator [{}].", getName());
        IndicatorStatus result = doRun();
        LOG.debug("Finished health check indicator run of [{}].", getName());

        return result;
    }

    protected abstract IndicatorStatus doRun();

    // Minutes without a result after an interruption and after this node started: what is reported first then is about
    // the outage.
    protected int settleMinutes() {
        return 0;
    }

    protected boolean monitoredFor(int minutes) {
        return !monitoringSince.isAfter(DateTime.now().minusMinutes(minutes));
    }

    protected DateTime notBeforeMonitoring(DateTime time) {
        return time.isBefore(monitoringSince) ? monitoringSince : time;
    }

    // Counted in the time in which nodes ran: nothing is worked off while no node runs.
    protected IndicatorStatus judgeWaitingSince(DateTime since, int orangeAfterMinutes, int redAfterMinutes) {
        long waited = secondsRunSince(since);

        if (waited > redAfterMinutes * 60L) {
            return IndicatorStatus.red(this);
        }

        return waited > orangeAfterMinutes * 60L ? IndicatorStatus.orange(this) : IndicatorStatus.green(this);
    }

    protected long secondsRunSince(DateTime since) {
        return (DateTime.now().getMillis() - since.getMillis()) / 1000 - interruptions.secondsSince(since);
    }

    public abstract String getId();
    public abstract String getName();
    public abstract SystemEventType getSystemEventType();

}
