package app.nzyme.core.dot11.monitoring.ssids;

import app.nzyme.core.taps.intake.DetectionReplay;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.periodicals.Periodical;
import app.nzyme.core.security.authentication.db.TenantEntry;
import app.nzyme.plugin.RegistryKey;
import com.google.common.collect.Lists;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

public class KnownSSIDMonitor extends Periodical {

    private static final Logger LOG = LogManager.getLogger(KnownSSIDMonitor.class);

    private static final int RETENTION_DAYS = 30;

    private static final String KNOWN_NETWORKS_REPLAY = "dot11_known_networks";
    private static final String HIDDEN_ACCESS_POINTS_REPLAY = "dot11_hidden_access_points";

    private static final int SIGNAL_STRENGTH_BUDGET_MS = 15000;
    private static final int SIGNAL_STRENGTH_TENANT_BUDGET_MS = 3000;

    private int signalStrengthRuns = 0;

    private final NzymeNode nzyme;
    private final KnownNetworkMonitor knownNetworks;
    private final HiddenAccessPointMonitor hiddenAccessPoints;

    public KnownSSIDMonitor(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.knownNetworks = new KnownNetworkMonitor(nzyme);
        this.hiddenAccessPoints = new HiddenAccessPointMonitor(nzyme);
    }

    @Override
    protected void execute() {
        List<TenantEntry> ranFor = Lists.newArrayList();

        for (TenantEntry tenant : nzyme.getAuthenticationService().findAllTenantsOfAllOrganizations()) {
            UUID organizationId = tenant.organizationUuid();
            UUID tenantId = tenant.uuid();

            boolean hiddenAccessPointsEnabled;
            int dwellTimeMinutes;
            boolean eventingEnabled;
            try {
                if (!isTrue(KnownSSIDsRegistryKeys.IS_ENABLED, organizationId, tenantId)) {
                    continue;
                }

                hiddenAccessPointsEnabled = isTrue(KnownSSIDsRegistryKeys.HIDDEN_ACCESS_POINTS_ENABLED, organizationId, tenantId);
                dwellTimeMinutes = KnownSSIDsRegistryKeys.dwellTimeMinutes(nzyme.getDatabaseCoreRegistry()
                        .getValue(KnownSSIDsRegistryKeys.DWELL_TIME_MINUTES.key(), organizationId, tenantId));
                eventingEnabled = isTrue(KnownSSIDsRegistryKeys.EVENTING_IS_ENABLED, organizationId, tenantId);
            } catch (Exception e) {
                LOG.error("Could not read SSID monitoring configuration of tenant [{}/{}]. Skipping.",
                        organizationId, tenantId, e);
                continue;
            }

            try {
                if (knownNetworks.runForTenant(organizationId, tenantId, dwellTimeMinutes, eventingEnabled)) {
                    ranFor.add(tenant);
                }
            } catch (Exception e) {
                LOG.error("Could not run SSID monitoring for tenant [{}/{}]. Skipping.", organizationId, tenantId, e);
            }

            if (hiddenAccessPointsEnabled) {
                try {
                    hiddenAccessPoints.runForTenant(organizationId, tenantId, dwellTimeMinutes, eventingEnabled);
                } catch (Exception e) {
                    LOG.error("Could not run hidden access point monitoring for tenant [{}/{}]. Skipping.",
                            organizationId, tenantId, e);
                }
            }
        }

        measureSignalStrength(ranFor);

        replayLateData();

        try {
            nzyme.getDot11().retentionCleanKnownNetworks(DateTime.now().minusDays(RETENTION_DAYS));
            nzyme.getDot11().hiddenAccessPoints().retentionClean(DateTime.now().minusDays(RETENTION_DAYS));
        } catch (Exception e) {
            LOG.error("Could not retention clean known networks.", e);
        }
    }

    // After the alerts of all tenants, so that measuring never delays them. Another tenant comes first in every run.
    private void measureSignalStrength(List<TenantEntry> tenants) {
        if (tenants.isEmpty()) {
            return;
        }

        Collections.rotate(tenants, -(signalStrengthRuns++ % tenants.size()));

        long deadline = System.currentTimeMillis() + SIGNAL_STRENGTH_BUDGET_MS;
        for (TenantEntry tenant : tenants) {
            long now = System.currentTimeMillis();
            if (now > deadline) {
                return;
            }

            try {
                knownNetworks.measureSignalStrength(tenant.organizationUuid(), tenant.uuid(),
                        Math.min(deadline, now + SIGNAL_STRENGTH_TENANT_BUDGET_MS));
            } catch (Exception e) {
                LOG.error("Could not measure signal strength of known networks of tenant [{}/{}]. Skipping.",
                        tenant.organizationUuid(), tenant.uuid(), e);
            }
        }
    }

    private boolean isTrue(RegistryKey key, UUID organizationId, UUID tenantId) {
        return nzyme.getDatabaseCoreRegistry().getValue(key.key(), organizationId, tenantId)
                .map("true"::equals)
                .orElse(false);
    }

    private void replayLateData() {
        DetectionReplay replay = nzyme.getTablesService().backfills().replay();
        DetectionReplay.Budget budget = DetectionReplay.Budget.of(this);

        for (TenantEntry tenant : DetectionReplay.inTurn(nzyme.getAuthenticationService().findAllTenantsOfAllOrganizations())) {
            UUID organizationId = tenant.organizationUuid();
            UUID tenantId = tenant.uuid();

            try {
                if (!isTrue(KnownSSIDsRegistryKeys.IS_ENABLED, organizationId, tenantId)) {
                    replay.skip(KNOWN_NETWORKS_REPLAY, organizationId, tenantId);
                    replay.skip(HIDDEN_ACCESS_POINTS_REPLAY, organizationId, tenantId);
                    continue;
                }

                int dwellTimeMinutes = KnownSSIDsRegistryKeys.dwellTimeMinutes(nzyme.getDatabaseCoreRegistry()
                        .getValue(KnownSSIDsRegistryKeys.DWELL_TIME_MINUTES.key(), organizationId, tenantId));

                replay.replayWindows(KNOWN_NETWORKS_REPLAY, organizationId, tenantId, () -> DwellTimeMonitor.REPLAY_STEP,
                        budget, moment -> knownNetworks.replayForTenant(organizationId, tenantId, dwellTimeMinutes, moment));

                if (isTrue(KnownSSIDsRegistryKeys.HIDDEN_ACCESS_POINTS_ENABLED, organizationId, tenantId)) {
                    replay.replayWindows(HIDDEN_ACCESS_POINTS_REPLAY, organizationId, tenantId,
                            () -> DwellTimeMonitor.REPLAY_STEP, budget,
                            moment -> hiddenAccessPoints.replayForTenant(organizationId, tenantId, dwellTimeMinutes, moment));
                } else {
                    replay.skip(HIDDEN_ACCESS_POINTS_REPLAY, organizationId, tenantId);
                }
            } catch (Exception e) {
                LOG.error("Could not run SSID monitoring over late data of tenant [{}/{}]. Skipping.",
                        organizationId, tenantId, e);
            }
        }
    }

    @Override
    public String getName() {
        return "KnownSSIDMonitor";
    }

}
