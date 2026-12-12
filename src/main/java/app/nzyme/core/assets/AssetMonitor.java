package app.nzyme.core.assets;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.TooMuchDataException;
import app.nzyme.core.detection.alerts.ObservationTime;
import app.nzyme.core.periodicals.Periodical;
import app.nzyme.core.security.authentication.db.TenantEntry;
import app.nzyme.core.taps.intake.DetectionReplay;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;
import org.joda.time.Duration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class AssetMonitor extends Periodical {

    private static final Logger LOG = LogManager.getLogger(AssetMonitor.class);

    private static final String REPLAY_NAME = "assets_statistics";

    // Less than a detector gets. They share the passes over late data, and a chart can wait.
    private static final Duration REPLAY_BUDGET = Duration.standardSeconds(5);

    private static final Duration SHORT_SPAN = Duration.standardMinutes(2);
    private static final int TIMEOUTS_BEFORE_GIVING_UP = 3;

    private final NzymeNode nzyme;
    private final ActiveAssetHistory history;

    private final Map<UUID, Integer> timeouts = new HashMap<>();

    public AssetMonitor(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.history = new ActiveAssetHistory(nzyme);
    }

    @Override
    protected void execute() {
        List<TenantEntry> tenants = nzyme.getAuthenticationService().findAllTenantsOfAllOrganizations();

        for (TenantEntry tenant : tenants) {
            try {
                LOG.debug("Processing asset statistics for tenant [{}/{}]", tenant.organizationUuid(), tenant.uuid());
                DateTime now = DateTime.now();
                long assetCount = nzyme.getAssetsManager().countActiveAssets(
                        tenant.organizationUuid(), tenant.uuid()
                );

                LOG.debug("Asset statistics for tenant [{}/{}]: Count: {}",
                        tenant.organizationUuid(), tenant.uuid(), assetCount);

                nzyme.getAssetsManager().writeAssetStatistics(
                        tenant.organizationUuid(), tenant.uuid(), assetCount, now
                );
            } catch (Exception e) {
                LOG.error("Could not process asset statistics for tenant [{}/{}]. Skipping.",
                        tenant.organizationUuid(), tenant.uuid());
            }
        }

        replayLateData(tenants);
    }

    // The counts above miss what a tap delivers late, and none are taken while the node is not running.
    private void replayLateData(List<TenantEntry> tenants) {
        DetectionReplay replay = nzyme.getTablesService().backfills().replay();
        DetectionReplay.Budget budget = DetectionReplay.Budget.of(this, REPLAY_BUDGET);

        for (TenantEntry tenant : DetectionReplay.inTurn(tenants)) {
            if (budget.isUsedUp()) {
                return;
            }

            try {
                if (!hasTimeToCount(replay, tenant)) {
                    continue;
                }

                boolean[] timedOut = new boolean[]{false};
                replay.replayWindows(REPLAY_NAME, tenant.organizationUuid(), tenant.uuid(),
                        () -> ActiveAssetHistory.STEP, budget, moment -> {
                            DateTime since = ObservationTime.since();
                            if (since == null) {
                                since = moment.minus(ActiveAssetHistory.STEP);
                            }

                            try {
                                history.rebuild(tenant.organizationUuid(), tenant.uuid(), since, moment);
                            } catch (TooMuchDataException e) {
                                timedOut[0] = true;
                                return false;
                            }

                            timeouts.remove(tenant.uuid());
                            return true;
                        });

                /*
                 * A step reads the same amount of data however short it is, so one that is too much stays too much.
                 * It is tried again because the first attempt after a restart reads from a cold cache, and then
                 * given up with everything else that is waiting, which was recorded by the same taps.
                 */
                if (timedOut[0] && timeouts.merge(tenant.uuid(), 1, Integer::sum) >= TIMEOUTS_BEFORE_GIVING_UP) {
                    timeouts.remove(tenant.uuid());
                    replay.skip(REPLAY_NAME, tenant.organizationUuid(), tenant.uuid());

                    LOG.warn("Taps of tenant [{}/{}] recorded too much to count the active assets of the time " +
                                    "they delivered late again. Keeping the counts of that time as they are.",
                            tenant.organizationUuid(), tenant.uuid());
                }
            } catch (Exception e) {
                LOG.error("Could not process asset statistics over late data of tenant [{}/{}]. Skipping.",
                        tenant.organizationUuid(), tenant.uuid(), e);
            }
        }
    }

    // Every pass reads an hour of what the taps recorded, however short the time it counts.
    private boolean hasTimeToCount(DetectionReplay replay, TenantEntry tenant) {
        boolean worthAPass = false;

        for (DetectionReplay.Span span : replay.pending(REPLAY_NAME, tenant.organizationUuid(), tenant.uuid())) {
            DateTime until = span.evaluableUntil();

            if (!span.delivered()) {
                // Of a tap that is still catching up, a full step is waited for.
                worthAPass |= !until.isBefore(span.from().plus(ActiveAssetHistory.STEP));
                continue;
            }

            /*
             * Reports that were late by a minute changed no count by more than that: an asset that they were the
             * first to show was counted a minute later. That is only so where counts were taken.
             */
            if (!span.started() && until.isBefore(span.from().plus(SHORT_SPAN)) && history.hasCountOfEveryMinute(
                    tenant.organizationUuid(), tenant.uuid(), span.from(), until)) {
                replay.finish(REPLAY_NAME, span.backfillId(), until);
            } else {
                worthAPass = true;
            }
        }

        return worthAPass;
    }

    @Override
    public String getName() {
        return "AssetMonitor";
    }

}
