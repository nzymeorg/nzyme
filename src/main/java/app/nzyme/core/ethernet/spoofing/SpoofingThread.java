package app.nzyme.core.ethernet.spoofing;

import app.nzyme.core.taps.intake.DetectionReplay;
import java.util.List;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.periodicals.Periodical;
import app.nzyme.core.security.authentication.db.TenantEntry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class SpoofingThread extends Periodical {

    private static final Logger LOG = LogManager.getLogger(SpoofingThread.class);

    private final NzymeNode nzyme;
    private final ArpSpoofingDetector arpDetector;
    private final DhcpSpoofingDetector dhcpDetector;
    private final NameResolutionSpoofingDetector nameresDetector;
    private final DnsSpoofingDetector dnsDetector;

    public SpoofingThread(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.arpDetector = new ArpSpoofingDetector(nzyme);
        this.dhcpDetector = new DhcpSpoofingDetector(nzyme);
        this.nameresDetector = new NameResolutionSpoofingDetector(nzyme);
        this.dnsDetector = new DnsSpoofingDetector(nzyme);
    }

    @Override
    protected void execute() {
        List<TenantEntry> tenants = nzyme.getAuthenticationService().findAllTenantsOfAllOrganizations();

        for (TenantEntry tenant : tenants) {
            try {
                arpDetector.runForTenant(tenant.organizationUuid(), tenant.uuid());
            } catch (Exception e) {
                LOG.error("Could not run ARP spoofing detection for tenant [{}/{}]. Skipping.",
                        tenant.organizationUuid(), tenant.uuid(), e);
            }

            try {
                dhcpDetector.runForTenant(tenant.organizationUuid(), tenant.uuid());
            } catch (Exception e) {
                LOG.error("Could not run DHCP spoofing detection for tenant [{}/{}]. Skipping.",
                        tenant.organizationUuid(), tenant.uuid(), e);
            }

            try {
                nameresDetector.runForTenant(tenant.organizationUuid(), tenant.uuid());
            } catch (Exception e) {
                LOG.error("Could not run name resolution spoofing detection for tenant [{}/{}]. Skipping.",
                        tenant.organizationUuid(), tenant.uuid(), e);
            }

            try {
                dnsDetector.runForTenant(tenant.organizationUuid(), tenant.uuid());
            } catch (Exception e) {
                LOG.error("Could not run DNS spoofing detection for tenant [{}/{}]. Skipping.",
                        tenant.organizationUuid(), tenant.uuid(), e);
            }
        }

        DetectionReplay.Budget budget = DetectionReplay.Budget.of(this);
        for (TenantEntry tenant : DetectionReplay.inTurn(tenants)) {
            // Each on its own and in turns: a detector that fails or has a week to go over must not keep the
            // others from their late data.
            List<Runnable> replays = List.of(
                    () -> arpDetector.replayForTenant(tenant.organizationUuid(), tenant.uuid(), budget),
                    () -> dhcpDetector.replayForTenant(tenant.organizationUuid(), tenant.uuid(), budget),
                    () -> nameresDetector.replayForTenant(tenant.organizationUuid(), tenant.uuid(), budget),
                    () -> dnsDetector.replayForTenant(tenant.organizationUuid(), tenant.uuid(), budget)
            );

            for (Runnable replay : DetectionReplay.inTurn(replays)) {
                try {
                    replay.run();
                } catch (Exception e) {
                    LOG.error("Could not run spoofing detection over late data of tenant [{}/{}]. Skipping.",
                            tenant.organizationUuid(), tenant.uuid(), e);
                }
            }
        }
    }

    @Override
    public String getName() {
        return "SpoofingThread";
    }

}
