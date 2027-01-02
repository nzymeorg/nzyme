package app.nzyme.core.monitors;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.monitors.db.MonitorEntry;
import app.nzyme.core.periodicals.Periodical;
import app.nzyme.core.taps.intake.DetectionReplay;
import app.nzyme.core.util.TimeRange;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;
import org.joda.time.Duration;

import java.util.List;

public class MonitorsThread extends Periodical {

    private static final Logger LOG = LogManager.getLogger(MonitorsThread.class);

    /*
     * A monitor that has been PENDING or EXECUTING for longer than this (or three times its interval, whichever
     * is longer) is considered stuck. This happens when a node restarts or a task is lost while the monitor is
     * in flight, because only the executing node sets the monitor back to IDLE.
     */
    public static final Duration MINIMUM_STUCK_TIMEOUT = Duration.standardMinutes(5);

    private static final String REPLAY_NAME_PREFIX = "monitor:";

    private final NzymeNode nzyme;

    /*
     * This thread runs on all nodes and checks if any monitors are, based on their configured interval, due
     * to execute. It immediately sets them to pending, so other nodes don't schedule the same monitor.
     */

    public MonitorsThread(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    @Override
    protected void execute() {
        List<MonitorEntry> monitors = nzyme.getMonitors().findAllMonitorsOfAllTenants();

        for (MonitorEntry monitor : monitors) {
            try {
                MonitorStatus status;
                try {
                    status = MonitorStatus.valueOf(monitor.status());
                } catch (IllegalArgumentException e) {
                    LOG.error("Unknown monitor status [{}]. Skipping.", monitor.status());
                    continue;
                }

                if (isStuck(monitor, status)) {
                    LOG.warn("Monitor [{}] has been in status [{}] since [{}]. Considering it stuck and " +
                            "resetting it to IDLE.", monitor.uuid(), status, monitor.statusChangedAt());
                    nzyme.getMonitors().setMonitorStatus(monitor.uuid(), MonitorStatus.IDLE);
                    status = MonitorStatus.IDLE;
                }

                boolean executionDue;
                if (monitor.lastRun() == null) {
                    executionDue = true;
                } else {
                    executionDue = !DateTime.now().isBefore(monitor.lastRun()
                                    .plusMinutes(monitor.interval())
                                    .minusSeconds(30));
                }

                if (!runs(monitor)) {
                    continue;
                }

                if (executionDue && status != MonitorStatus.PENDING && status != MonitorStatus.EXECUTING) {
                    nzyme.getMonitors().setMonitorStatus(monitor.uuid(), MonitorStatus.PENDING);
                    
                    nzyme.getTasksQueue().publish(new MonitorExecutionTask(monitor));
                    LOG.debug("Submitted execution task for due monitor [{}].", monitor.uuid());
                } else {
                    LOG.debug("Monitor [{}] not due for execution: [{}/{}/{}]",
                            monitor.uuid(), monitor.interval(), monitor.lastRun(), monitor.status());
                }
            } catch (Exception e) {
                LOG.error("Could not run monitor [{}] execution check. Skipping.", monitor.uuid(), e);
            }
        }

        replayLateData(monitors);
    }

    /*
     * A monitor counts what was recorded in the time before now. What a tap delivered late was recorded before
     * that, so each monitor is also evaluated for the time of that data, at the pace it is normally run at.
     */
    private void replayLateData(List<MonitorEntry> monitors) {
        DetectionReplay replay = nzyme.getTablesService().backfills().replay();
        DetectionReplay.Budget budget = DetectionReplay.Budget.of(this);
        MonitorEvaluation evaluation = new MonitorEvaluation(nzyme);

        for (MonitorEntry monitor : DetectionReplay.inTurn(monitors)) {
            if (!runs(monitor)) {
                continue;
            }

            try {
                MonitorType type = MonitorType.valueOf(monitor.type());

                replay.replayWindows(
                        REPLAY_NAME_PREFIX + monitor.uuid(),
                        monitor.organizationId(),
                        monitor.tenantId(),
                        () -> Duration.standardMinutes(Math.max(1, Math.min(monitor.interval(), monitor.lookback()))),
                        budget,
                        moment -> {
                            if (!moment.isBefore(monitor.createdAt())
                                    && (monitor.enabledAt() == null || !moment.isBefore(monitor.enabledAt()))) {
                                evaluation.evaluate(monitor, type, TimeRange.create(
                                        moment.minusMinutes(monitor.lookback()), moment, false), moment);
                            }

                            return true;
                        }
                );
            } catch (Exception e) {
                LOG.error("Could not run monitor [{}] over late data. Skipping.", monitor.uuid(), e);
            }
        }
    }

    private boolean runs(MonitorEntry monitor) {
        return monitor.enabled() && nzyme.getMonitors().connect().runnable(monitor);
    }

    public static boolean isStuck(MonitorEntry monitor, MonitorStatus status) {
        if (status != MonitorStatus.PENDING && status != MonitorStatus.EXECUTING) {
            return false;
        }

        // Monitors that changed status before the status timestamp existed are stuck by definition.
        if (monitor.statusChangedAt() == null) {
            return true;
        }

        Duration intervalBased = Duration.standardMinutes(monitor.interval()).multipliedBy(3);
        Duration timeout = intervalBased.isLongerThan(MINIMUM_STUCK_TIMEOUT) ? intervalBased : MINIMUM_STUCK_TIMEOUT;

        return monitor.statusChangedAt().plus(timeout).isBefore(DateTime.now());
    }

    @Override
    public String getName() {
        return "MonitorsThread";
    }
}
