package app.nzyme.core.tables.ethernet;

import app.nzyme.core.assets.AssetMdnsServices;
import app.nzyme.core.assets.profile.AssetAttributeDimension;
import app.nzyme.core.assets.profile.AssetProfileBatch;
import app.nzyme.core.assets.recognition.DeviceRecognition;
import app.nzyme.core.rest.resources.taps.reports.tables.mdns.MdnsServiceReport;
import app.nzyme.core.rest.resources.taps.reports.tables.mdns.MdnsServicesReport;
import app.nzyme.core.tables.DataTable;
import app.nzyme.core.tables.TablesService;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.util.MetricNames;
import com.codahale.metrics.Timer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public class MdnsServicesTable implements DataTable {

    private static final Logger LOG = LogManager.getLogger(MdnsServicesTable.class);

    private static final int MAX_SERVICES_PER_REPORT = 10_000;
    private static final int MAX_SERVICES_READ = 50_000;

    private final Timer totalReportTimer;

    private final TablesService tablesService;

    public MdnsServicesTable(TablesService tablesService) {
        this.tablesService = tablesService;

        this.totalReportTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.MDNS_TOTAL_REPORT_PROCESSING_TIMER);
    }

    public void handleReport(UUID tapUuid, DateTime timestamp, MdnsServicesReport report) {
        if (report.services().isEmpty()) {
            return;
        }

        try (Timer.Context ignored = totalReportTimer.time()) {
            Optional<Tap> tap = tablesService.getNzyme().getTapManager().findTap(tapUuid);
            if (tap.isEmpty() || tap.get().organizationId() == null || tap.get().tenantId() == null) {
                return;
            }

            List<AssetMdnsServices.Announcement> announcements = new ArrayList<>();
            for (MdnsServiceReport s : report.services()) {
                if (announcements.size() >= MAX_SERVICES_READ) {
                    break;
                }

                if (s == null) {
                    continue;
                }

                AssetMdnsServices.announcement(s.responderMac(), s.responderAddress(), s.serviceType(), s.instance(),
                        s.host(), s.port(), s.txt(), s.count(), s.firstSeen(), s.lastSeen(), timestamp)
                        .ifPresent(announcements::add);
            }

            if (announcements.isEmpty()) {
                return;
            }

            tablesService.getNzyme().getDatabase().useTransaction(handle -> {
                AssetProfileBatch profile = new AssetProfileBatch(
                        tap.get(), tablesService.getNzyme().getEthernet().internalAddresses().ofTap(tap.get())
                );

                /*
                 * mDNS does not leave the link, so the sender is the device itself, unless something repeats the
                 * answers of others. Only an asset that answers from an address it claimed is taken at its word.
                 */
                Set<AssetProfileBatch.Sender> senders = new HashSet<>();
                for (AssetMdnsServices.Announcement a : announcements) {
                    senders.add(new AssetProfileBatch.Sender(a.mac(), a.address()));
                }
                Set<AssetProfileBatch.Sender> claimed = profile.claimedSenders(handle, senders);

                // Cut after the claims were checked, so that senders without one cannot push the others out.
                List<AssetMdnsServices.Announcement> accepted = new ArrayList<>();
                Map<String, Set<String>> typesOfSender = new HashMap<>();
                for (AssetMdnsServices.Announcement a : announcements) {
                    if (!claimed.contains(new AssetProfileBatch.Sender(a.mac(), a.address()))) {
                        continue;
                    }

                    if (accepted.size() >= MAX_SERVICES_PER_REPORT) {
                        LOG.warn("Tap [{}] reported more than <{}> mDNS services of known assets at once. " +
                                "Reading the first ones.", tapUuid, MAX_SERVICES_PER_REPORT);
                        break;
                    }

                    Set<String> types = typesOfSender.computeIfAbsent(a.mac(), k -> new HashSet<>());
                    if (types.size() >= AssetMdnsServices.MAX_SERVICES_PER_ASSET && !types.contains(a.serviceType())) {
                        continue;
                    }
                    types.add(a.serviceType());

                    accepted.add(a);
                }

                if (accepted.isEmpty()) {
                    return;
                }

                Set<String> news = AssetMdnsServices.write(handle, tap.get().organizationId(), tap.get().tenantId(),
                        accepted);

                for (AssetMdnsServices.Announcement a : accepted) {
                    profile.attribute(a.mac(), AssetAttributeDimension.MDNS_SERVICE, a.serviceType(), a.firstSeen(),
                            a.count());
                    profile.attribute(a.mac(), AssetAttributeDimension.MDNS_SERVICE, a.serviceType(), a.lastSeen(), 0);
                    profile.tap(a.mac(), a.lastSeen(), 1);
                }
                profile.flush(handle);

                if (DeviceRecognition.isMarkingMdns()) {
                    DeviceRecognition.markDirty(handle, tap.get().organizationId(), tap.get().tenantId(), news);
                }
            });
        }
    }

    @Override
    public void retentionClean() {
        // NOOP. Database cleaned by category/tenant independently.
    }

}
