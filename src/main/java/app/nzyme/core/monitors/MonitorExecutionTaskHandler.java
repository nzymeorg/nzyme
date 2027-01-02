package app.nzyme.core.monitors;

import app.nzyme.core.database.TooMuchDataException;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.monitors.db.MonitorEntry;
import app.nzyme.core.util.MetricNames;
import app.nzyme.core.util.TimeRangeFactory;
import app.nzyme.plugin.distributed.tasksqueue.ReceivedTask;
import app.nzyme.plugin.distributed.tasksqueue.TaskHandler;
import app.nzyme.plugin.distributed.tasksqueue.TaskProcessingResult;
import com.codahale.metrics.Timer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.datatype.joda.JodaModule;

import java.util.Optional;


public class MonitorExecutionTaskHandler implements TaskHandler {

    private static final Logger LOG = LogManager.getLogger(MonitorExecutionTaskHandler.class);

    private final NzymeNode nzyme;
    private final ObjectMapper om;

    public MonitorExecutionTaskHandler(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.om = JsonMapper.builder()
                .addModule(new JodaModule())
                .build();
    }

    @Override
    public TaskProcessingResult handle(ReceivedTask task) {
        LOG.trace("Received task {}", task);

        DateTime now = DateTime.now();

        MonitorEntry queued;
        try {
            queued = this.om.readValue(
                    (String) task.parametersMap().get("monitor"),
                    MonitorEntry.class
            );
        } catch (JacksonException e) {
            LOG.error("Could not deserialize monitor.", e);
            return TaskProcessingResult.FAILURE;
        }

        // Read again: the monitor may have been changed, switched off or deleted since the task was queued.
        Optional<MonitorEntry> current = nzyme.getMonitors().find(queued.uuid());
        if (current.isEmpty()) {
            return TaskProcessingResult.SUCCESS;
        }

        MonitorEntry monitor = current.get();
        if (!monitor.enabled() || !nzyme.getMonitors().connect().runnable(monitor)) {
            nzyme.getMonitors().setMonitorStatus(monitor.uuid(), MonitorStatus.IDLE);
            return TaskProcessingResult.SUCCESS;
        }

        LOG.debug("Received task to execute monitor [{}].", monitor.uuid());

        MonitorType type;
        try {
            type = MonitorType.valueOf(monitor.type());
        } catch (IllegalArgumentException e) {
            LOG.error("Unknown monitor type [{}]. Skipping.", monitor.type());
            return TaskProcessingResult.FAILURE;
        }

        Timer timer = nzyme.getMetrics().timer(MetricNames.MONITOR_EXECUTION_TIMER_BASE + monitor.uuid());
        try (Timer.Context ignored = timer.time()) {
            nzyme.getMonitors().setMonitorStatus(monitor.uuid(), MonitorStatus.EXECUTING);

            new MonitorEvaluation(nzyme).evaluate(monitor, type, TimeRangeFactory.relative(monitor.lookback()), now);

            nzyme.getMonitors().setLastExecutionTimeOfMonitor(monitor.uuid(), now, false);
        } catch (TooMuchDataException e) {
            // Counted as a run, so that the monitor is tried again after its interval and not every minute.
            LOG.warn("Monitor [{}] ({}) of tenant [{}] of organization [{}] could not be evaluated within its time " +
                            "limit and raised no alert for this run.",
                    monitor.name(), monitor.uuid(), monitor.tenantId(), monitor.organizationId());
            nzyme.getMonitors().setLastExecutionTimeOfMonitor(monitor.uuid(), now, true);
        } catch (Exception e) {
            LOG.error("Could not execute monitor [{}].", monitor.uuid(), e);
        } finally {
            try {
                nzyme.getMonitors().setMonitorStatus(monitor.uuid(), MonitorStatus.IDLE);
            } catch (Exception e) {
                LOG.error("Could not set monitor [{}] status to IDLE. Skipping.", monitor.uuid(), e);
            }
        }

        return TaskProcessingResult.SUCCESS;
    }

    @Override
    public String getName() {
        return "Monitor Execution";
    }
}
