package app.nzyme.core.monitoring.health;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.events.types.SystemEvent;
import app.nzyme.core.monitoring.health.db.IndicatorStatus;
import app.nzyme.core.monitoring.health.indicators.*;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Maps;
import com.google.common.util.concurrent.ThreadFactoryBuilder;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class HealthMonitor {

    private static final Logger LOG = LogManager.getLogger(HealthMonitor.class);

    private static final int INTERRUPTED_AFTER_MINUTES = 2;

    private static final int INTERRUPTIONS_KEPT_DAYS = 30;

    public record Interruption(DateTime from, DateTime until) {
        public long secondsWithin(DateTime start, DateTime end) {
            long overlap = Math.min(until.getMillis(), end.getMillis()) - Math.max(from.getMillis(), start.getMillis());
            return Math.max(0, overlap / 1000);
        }
    }

    private final NzymeNode nzyme;

    // Built once, because indicators keep samples between runs.
    private List<Indicator> checks;

    private DateTime runningSince;

    public HealthMonitor(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public void initialize() {
        Executors.newSingleThreadScheduledExecutor(
                new ThreadFactoryBuilder()
                        .setNameFormat("node-metrics-updater-%d")
                        .setDaemon(true)
                        .build()
        ).scheduleAtFixedRate(this::runChecks, 0, 1, TimeUnit.MINUTES);
    }

    private void runChecks() {
        // Anything thrown out of this method ends the schedule for good.
        try {
            LOG.debug("Running health monitor checks.");

            if (checks == null) {
                checks = buildChecks();
                runningSince = DateTime.now();
            }

            runChecks(beginRun(), runningSince);
            endRun();

            LOG.debug("Finished running health monitor checks.");
        } catch (Throwable e) {
            LOG.error("Could not run health monitor checks.", e);
        }
    }

    private List<Indicator> buildChecks() {
        // Add all checks/indicators here.
        return new ImmutableList.Builder<Indicator>()
                .add(new NodeClockIndicator(nzyme.getNodeManager()))
                .add(new CryptoSyncIndicator(nzyme.getCrypto()))
                .add(new DatabaseClockIndicator(nzyme.getDatabase(), nzyme.getConfiguration().ntpServer()))
                .add(new TapClockIndicator(nzyme.getTapManager()))
                .add(new NodeOfflineIndicator(nzyme.getNodeManager()))
                .add(new TapOfflineIndicator(nzyme.getTapManager()))
                .add(new TapThroughputIndicator(nzyme.getTapManager()))
                .add(new TapDropIndicator(nzyme.getTapManager()))
                .add(new TapOffloadIndicator(nzyme.getTapManager()))
                .add(new TapJournalIndicator(nzyme.getTapManager()))
                .add(new TapBufferIndicator(nzyme.getTapManager()))
                .add(new TapErrorIndicator(nzyme.getTapManager()))
                .add(new TapFilePermissionsIndicator(nzyme.getTapManager()))
                .add(new NodeFilePermissionsIndicator(nzyme))
                .add(new NodeHeapIndicator(nzyme))
                .add(new TLSExpirationIndicator(nzyme.getCrypto(), nzyme.getNodeManager()))
                .add(new TasksQueueTaskFailureIndicator(nzyme.getTasksQueue()))
                .add(new TasksQueueTaskStuckIndicator(nzyme.getTasksQueue()))
                .add(new MessageBusMessageFailureIndicator(nzyme.getMessageBus()))
                .add(new MessageBusMessageStuckIndicator(nzyme.getMessageBus()))
                .add(new ConnectIndicator(nzyme))
                .add(new AssetIdentityBacklogIndicator(nzyme.getAssetsManager().identity()))
                .add(new DeviceRecognitionBacklogIndicator(nzyme.getAssetsManager().recognition()))
                .add(new SegmentationLagIndicator(nzyme.getEthernet().segmentation()))
                .add(new DatabaseConfigurationIndicator(nzyme.getDatabaseMaintenance()))
                .add(new DatabaseVacuumIndicator(nzyme.getDatabaseMaintenance()))
                .add(new DatabaseBloatIndicator(nzyme.getDatabaseMaintenance()))
                .add(new DatabasePerformanceIndicator(nzyme.getDatabaseMaintenance()))
                .add(new DatabaseTransactionsIndicator(nzyme.getDatabaseMaintenance()))
                .add(new MonitorTimeoutIndicator(nzyme.getMonitors()))
                .build();
    }

    private void runChecks(DateTime monitoringSince, DateTime runningSince) {
        // Pull all indicators status and active/inactive state.
        Map<String, IndicatorStatus> previousIndicators = Maps.newHashMap();
        for (IndicatorStatus status : getIndicatorStatus()) {
            previousIndicators.put(status.indicatorId(), status);
        }

        for (Indicator check : checks) {
            try {
                // TODO do not pull
                if (!indicatorIsActive(check.getId())) {
                    continue;
                }

                DateTime now = DateTime.now();
                IndicatorStatus status = check.run(monitoringSince, runningSince, this::interruptedSecondsSince);

                if (status == Indicator.NO_RESULT) {
                    continue;
                }

                // Write to database.
                nzyme.getDatabase().useHandle(handle ->
                        handle.createUpdate("INSERT INTO health_indicators(indicator_id, indicator_name, level, " +
                                        "last_checked) VALUES(:indicator_id, :indicator_name, :level, :last_checked) " +
                                        "ON CONFLICT(indicator_id) DO UPDATE SET indicator_name = :indicator_name, " +
                                        "level = :level, last_checked = :last_checked")
                                .bind("indicator_id", check.getId())
                                .bind("indicator_name", check.getName())
                                .bind("level", status.resultLevel().toString().toUpperCase())
                                .bind("last_checked", now)
                                .execute()
                );

                // Trigger notification if status changed since last run and if last run
                IndicatorStatus previousStatus = previousIndicators.get(check.getId());
                if (previousStatus == null || !previousStatus.resultLevel().equals(status.resultLevel()))
                    nzyme.getEventEngine().processEvent(
                            SystemEvent.create(
                                    check.getSystemEventType(),
                                    now,
                                    "Health Monitor [" + check.getName() + "]: <" + status.resultLevel() + ">"
                            ),
                            null, null
                    );
            } catch(Throwable e) {
                LOG.error("Could not run health check indicator. Skipping.", e);
            }
        }
    }

    // The time is counted back on the clock of this node from what the database says has passed, because indicators
    // compare it with that clock.
    private DateTime beginRun() {
        return nzyme.getDatabase().inTransaction(handle -> {
            handle.createUpdate("INSERT INTO health_monitor_state(id, last_run_at) " +
                            "SELECT 1, COALESCE(MAX(last_checked), NOW()) FROM health_indicators " +
                            "ON CONFLICT (id) DO NOTHING")
                    .execute();

            // The row is locked, so that of several nodes that find the last run too old only one records it.
            Map<String, Object> state = handle.createQuery("SELECT last_run_at, " +
                            "last_run_at < NOW() - :minutes * INTERVAL '1 minute' AS interrupted " +
                            "FROM health_monitor_state WHERE id = 1 FOR UPDATE")
                    .bind("minutes", INTERRUPTED_AFTER_MINUTES)
                    .mapToMap()
                    .one();

            if ((Boolean) state.get("interrupted")) {
                handle.createUpdate("UPDATE health_monitor_state SET interrupted_at = last_run_at, " +
                                "resumed_at = NOW(), last_run_at = NOW() WHERE id = 1")
                        .execute();
                handle.createUpdate("INSERT INTO health_monitor_interruptions(interrupted_at, resumed_at) " +
                                "VALUES(:interrupted_at, NOW())")
                        .bind("interrupted_at", state.get("last_run_at"))
                        .execute();
                handle.createUpdate("DELETE FROM health_monitor_interruptions " +
                                "WHERE resumed_at < NOW() - :days * INTERVAL '1 day'")
                        .bind("days", INTERRUPTIONS_KEPT_DAYS)
                        .execute();

                LOG.info("No node ran health checks since [{}]. Indicators do not count the time until now.",
                        state.get("last_run_at"));
            } else {
                handle.createUpdate("UPDATE health_monitor_state SET last_run_at = NOW() WHERE id = 1").execute();
            }

            long secondsSince = handle.createQuery("SELECT COALESCE(CAST(EXTRACT(EPOCH FROM " +
                            "(NOW() - resumed_at)) AS bigint), -1) FROM health_monitor_state WHERE id = 1")
                    .mapTo(Long.class)
                    .one();

            return secondsSince < 0 ? new DateTime(0) : DateTime.now().minusSeconds((int) secondsSince);
        });
    }

    // Written at the end as well, so that a run that takes longer than the limit is not an interruption.
    private void endRun() {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE health_monitor_state SET last_run_at = NOW() WHERE id = 1").execute()
        );
    }

    private long interruptedSecondsSince(DateTime since) {
        DateTime now = DateTime.now();

        return findInterruptions(since).stream().mapToLong(i -> i.secondsWithin(since, now)).sum();
    }

    public List<Interruption> findInterruptions(DateTime since) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT interrupted_at, resumed_at FROM health_monitor_interruptions " +
                                "WHERE resumed_at >= :since ORDER BY resumed_at ASC")
                        .bind("since", since)
                        .map((rs, ctx) -> new Interruption(
                                new DateTime(rs.getTimestamp("interrupted_at")),
                                new DateTime(rs.getTimestamp("resumed_at"))
                        ))
                        .list()
        );
    }

    public List<IndicatorStatus> getIndicatorStatus() {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT indicator_id, indicator_name, level, last_checked, active " +
                                "FROM health_indicators")
                        .mapTo(IndicatorStatus.class)
                        .list()
        );
    }

    public void updateIndicatorActivationState(String indicatorId, boolean active) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE health_indicators SET active = :active WHERE indicator_id = :indicator_id")
                        .bind("active", active)
                        .bind("indicator_id", indicatorId)
                        .execute()
        );
    }

    public boolean indicatorIsActive(String indicatorId) {
        Optional<Boolean> active = nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT active FROM health_indicators WHERE indicator_id = :indicator_id")
                        .bind("indicator_id", indicatorId)
                        .mapTo(Boolean.class)
                        .findFirst()
        );

        // An indicator is active if no db entry exists yet. (Could be the first run.)
        return active.orElse(true);
    }

}
