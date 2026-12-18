package app.nzyme.core.assets.routers;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.periodicals.Periodical;
import app.nzyme.core.security.authentication.db.TenantEntry;
import app.nzyme.core.util.MetricNames;
import com.codahale.metrics.Timer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class RouterDetectionThread extends Periodical {

    private static final Logger LOG = LogManager.getLogger(RouterDetectionThread.class);

    private final NzymeNode nzyme;
    private final RouterDetector detector;

    private final Timer timer;

    public RouterDetectionThread(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.detector = new RouterDetector(nzyme);

        this.timer = nzyme.getMetrics().timer(MetricNames.ROUTER_DETECTION_RUN_TIMER);
    }

    @Override
    protected void execute() {
        for (TenantEntry tenant : nzyme.getAuthenticationService().findAllTenantsOfAllOrganizations()) {
            try (Timer.Context ignored = timer.time()) {
                detector.runForTenant(tenant.organizationUuid(), tenant.uuid());
            } catch (Exception e) {
                LOG.error("Could not run router detection for tenant [{}/{}]. Skipping.",
                        tenant.organizationUuid(), tenant.uuid(), e);
            }
        }
    }

    @Override
    public String getName() {
        return "RouterDetectionThread";
    }

}
