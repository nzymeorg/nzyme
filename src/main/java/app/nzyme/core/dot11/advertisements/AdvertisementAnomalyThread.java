package app.nzyme.core.dot11.advertisements;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.periodicals.Periodical;
import app.nzyme.core.security.authentication.db.TenantEntry;
import app.nzyme.core.taps.intake.DetectionReplay;
import com.google.common.base.Supplier;
import com.google.common.base.Suppliers;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.List;
import java.util.Set;
import java.util.UUID;

public class AdvertisementAnomalyThread extends Periodical {

    private static final Logger LOG = LogManager.getLogger(AdvertisementAnomalyThread.class);

    private static final long RUN_BUDGET_MS = 30000;

    private final NzymeNode nzyme;
    private final AdvertisementAnomalyDetector detector;

    public AdvertisementAnomalyThread(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.detector = new AdvertisementAnomalyDetector(nzyme);
    }

    @Override
    protected void execute() {
        List<TenantEntry> tenants = DetectionReplay.inTurn(
                nzyme.getAuthenticationService().findAllTenantsOfAllOrganizations()
        );

        long deadline = System.currentTimeMillis() + RUN_BUDGET_MS;
        for (TenantEntry tenant : tenants) {
            if (System.currentTimeMillis() >= deadline) {
                LOG.warn("Advertisement anomaly detection did not get to all tenants in this run. Every run begins " +
                        "with another one.");
                break;
            }

            try {
                detector.runForTenant(tenant.organizationUuid(), tenant.uuid(), null, null);
            } catch (Exception e) {
                LOG.error("Could not run advertisement anomaly detection for tenant [{}/{}]. Skipping.",
                        tenant.organizationUuid(), tenant.uuid(), e);
            }
        }

        DetectionReplay replay = nzyme.getTablesService().backfills().replay();
        DetectionReplay.Budget budget = DetectionReplay.Budget.of(this);
        for (TenantEntry tenant : tenants) {
            try {
                // Only the taps that delivered late: what a user deleted at another tap would come back otherwise.
                Supplier<Set<UUID>> lateTaps = Suppliers.memoize(() -> replay.tapsInReplay(
                        AdvertisementAnomalyDetector.REPLAY_NAME, tenant.organizationUuid(), tenant.uuid()));

                replay.replayWindows(AdvertisementAnomalyDetector.REPLAY_NAME, tenant.organizationUuid(),
                        tenant.uuid(), () -> DetectionReplay.stepOf(AdvertisementAnomalyDetector.WINDOW_MINUTES),
                        budget, moment -> detector.runForTenant(tenant.organizationUuid(), tenant.uuid(), moment,
                                lateTaps.get()));
            } catch (Exception e) {
                LOG.error("Could not run advertisement anomaly detection over late data of tenant [{}/{}]. " +
                        "Skipping.", tenant.organizationUuid(), tenant.uuid(), e);
            }
        }
    }

    @Override
    public String getName() {
        return "802.11 Advertisement Anomaly Detector";
    }

}
