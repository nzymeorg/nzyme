package app.nzyme.core.monitoring.health.indicators;

import app.nzyme.core.events.types.SystemEventType;
import app.nzyme.core.monitoring.health.Indicator;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import app.nzyme.core.monitors.Monitors;
import org.joda.time.DateTime;

public class MonitorTimeoutIndicator extends Indicator {

    private static final int KEPT_MINUTES = 60;

    private final Monitors monitors;

    public MonitorTimeoutIndicator(Monitors monitors) {
        this.monitors = monitors;
    }

    @Override
    protected IndicatorStatus doRun() {
        for (Monitors.EvaluationTimeout timeout : monitors.findEvaluationTimeouts(DateTime.now().minusDays(1))) {
            /*
             * A monitor whose last run timed out counts until its next run is overdue: a monitor that is no longer
             * run, like one that Nzyme Connect stopped providing, never gets a run that clears it. Time in which no
             * node ran is not counted, because no monitor ran in it either.
             */
            int keptMinutes = timeout.lastRunTimedOut() ? timeout.interval() + KEPT_MINUTES : KEPT_MINUTES;

            if (secondsRunSince(timeout.timedOutAt()) <= keptMinutes * 60L) {
                return IndicatorStatus.orange(this);
            }
        }

        return IndicatorStatus.green(this);
    }

    @Override
    public String getId() {
        return "monitor_timeout";
    }

    @Override
    public String getName() {
        return "Monitor Timeout";
    }

    @Override
    public SystemEventType getSystemEventType() {
        return SystemEventType.HEALTH_INDICATOR_MONITOR_TIMEOUT_TOGGLED;
    }

}
