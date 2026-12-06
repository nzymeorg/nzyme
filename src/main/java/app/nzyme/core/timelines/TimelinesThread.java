package app.nzyme.core.timelines;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.security.authentication.db.TenantEntry;
import app.nzyme.core.taps.intake.DetectionReplay;
import app.nzyme.core.timelines.tasks.Dot11BSSIDTimelineCalculationTaskHandler;
import app.nzyme.core.timelines.tasks.Dot11SSIDTimelineCalculationTaskHandler;
import app.nzyme.core.periodicals.Periodical;
import app.nzyme.core.timelines.tasks.Dot11BSSIDTimelineCalculationTask;
import app.nzyme.core.timelines.tasks.Dot11SSIDTimelineCalculationTask;
import app.nzyme.plugin.RegistryKey;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;
import org.joda.time.Duration;

import java.rmi.registry.Registry;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public class TimelinesThread extends Periodical {

    private static final Logger LOG = LogManager.getLogger(TimelinesThread.class);

    private static final String BSSIDS_REPLAY_NAME = "timelines_dot11_bssids";
    private static final String SSIDS_REPLAY_NAME = "timelines_dot11_ssids";
    private static final Duration REPLAY_STEP = Duration.standardMinutes(Timelines.EVENT_HORIZON_MINUTES);

    private final NzymeNode nzyme;

    private final Dot11BSSIDTimelineCalculationTaskHandler bssids;
    private final Dot11SSIDTimelineCalculationTaskHandler ssids;

    /*
     * This thread runs on all nodes and submits a task to run timeline calculations if due. This makes sure that only
     * one node is calculating timelines.
     */

    public TimelinesThread(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.bssids = new Dot11BSSIDTimelineCalculationTaskHandler(nzyme);
        this.ssids = new Dot11SSIDTimelineCalculationTaskHandler(nzyme);
    }

    @Override
    protected void execute() {
        try {
            // 802.11 BSSIDs
            Optional<DateTime> bssidsLastExecution = getLastExecutionTime(
                    TimelinesRegistryKeys.TIMELINES_DOT11_BSSIDS_LAST_EXECUTION
            );
            if (checkForPendingExecution(bssidsLastExecution)) {
                nzyme.getTasksQueue().publish(new Dot11BSSIDTimelineCalculationTask());
            }

            // 802.11 SSIDs
            Optional<DateTime> ssidsLastExecution = getLastExecutionTime(
                    TimelinesRegistryKeys.TIMELINES_DOT11_SSIDS_LAST_EXECUTION
            );
            if (checkForPendingExecution(ssidsLastExecution)) {
                nzyme.getTasksQueue().publish(new Dot11SSIDTimelineCalculationTask());
            }

            // 802.11 Connected Clients

            // 802.11 Disconnected Clients
        } catch (Exception e) {
            LOG.error("Could not schedule timeline calculations.", e);
        }

        replayLateData();
    }

    // The calculations above look at the last minutes. What a tap delivered late was recorded before that.
    private void replayLateData() {
        DetectionReplay replay = nzyme.getTablesService().backfills().replay();
        DetectionReplay.Budget budget = DetectionReplay.Budget.of(this);

        for (TenantEntry tenant : DetectionReplay.inTurn(nzyme.getAuthenticationService().findAllTenantsOfAllOrganizations())) {
            try {
                Set<UUID> lateBssidTaps = replay.tapsInReplay(BSSIDS_REPLAY_NAME, tenant.organizationUuid(), tenant.uuid());
                replay.replayWindows(BSSIDS_REPLAY_NAME, tenant.organizationUuid(), tenant.uuid(), () -> REPLAY_STEP,
                        budget, moment -> {
                            bssids.replay(tenant, moment, lateBssidTaps);
                            return true;
                        });

                Set<UUID> lateSsidTaps = replay.tapsInReplay(SSIDS_REPLAY_NAME, tenant.organizationUuid(), tenant.uuid());
                replay.replayWindows(SSIDS_REPLAY_NAME, tenant.organizationUuid(), tenant.uuid(), () -> REPLAY_STEP,
                        budget, moment -> {
                            ssids.replay(tenant, moment, lateSsidTaps);
                            return true;
                        });
            } catch (Exception e) {
                LOG.error("Could not calculate timelines over late data of tenant [{}/{}]. Skipping.",
                        tenant.organizationUuid(), tenant.uuid(), e);
            }
        }
    }

    @Override
    public String getName() {
        return "TimelinesThread";
    }

    private Optional<DateTime> getLastExecutionTime(RegistryKey registryKey) {
        return nzyme.getDatabaseCoreRegistry().getValue(registryKey.key()).map(DateTime::parse);
    }

    private boolean checkForPendingExecution(Optional<DateTime> lastExecution) {
        return lastExecution.isEmpty()
                || lastExecution.get().isBefore(DateTime.now().minusMinutes(1).plusSeconds(10));
    }

}
