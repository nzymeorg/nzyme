package app.nzyme.core.tables.ethernet;

import java.util.Comparator;
import com.google.common.collect.Lists;
import app.nzyme.core.assets.AssetManager;
import app.nzyme.core.assets.profile.AssetProfileBatch;
import app.nzyme.core.assets.AssetInformation;
import app.nzyme.core.rest.resources.taps.reports.tables.arp.ArpPacketReport;
import app.nzyme.core.rest.resources.taps.reports.tables.arp.ArpPacketsReport;
import app.nzyme.core.tables.DataTable;
import app.nzyme.core.tables.TablesService;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.util.MetricNames;
import com.codahale.metrics.Timer;
import com.google.common.collect.Maps;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.joda.time.DateTime;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class ARPTable implements DataTable {

    private static final Logger LOG = LogManager.getLogger(DataTable.class);

    private final Timer totalReportTimer;
    private final Timer assetRegistrationTimer;

    private final TablesService tablesService;

    public ARPTable(TablesService tablesService) {
        this.tablesService = tablesService;

        this.totalReportTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.ARP_TOTAL_REPORT_PROCESSING_TIMER);

        this.assetRegistrationTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.ARP_ASSET_REGISTRATION_PROCESSING_TIMER);
    }

    public void handleReport(UUID tapUuid, DateTime timestamp, ArpPacketsReport report) {
        try (Timer.Context ignored = totalReportTimer.time()) {
            Optional<Tap> tap = tablesService.getNzyme().getTapManager().findTap(tapUuid);
            if (tap.isEmpty()) {
                throw new RuntimeException("Reporting tap [" + tapUuid + "] not found. Not processing report.");
            }

            List<AssetManager.NewAsset> newAssets = tablesService.getNzyme().getDatabase().inTransaction(handle -> {
                PreparedBatch insertBatch = handle.prepareBatch("INSERT INTO arp_packets(uuid, tap_uuid, " +
                        "ethernet_source_mac, ethernet_destination_mac, hardware_type, protocol_type, operation, " +
                        "arp_sender_mac, arp_sender_address, arp_target_mac, arp_target_address, size, " +
                        "timestamp, created_at) VALUES(:uuid, :tap_uuid, :ethernet_source_mac, " +
                        ":ethernet_destination_mac, :hardware_type, :protocol_type, :operation, :arp_sender_mac, " +
                        ":arp_sender_address::inet, :arp_target_mac, :arp_target_address::inet, :size, " +
                        ":timestamp, :created_at)");

                for (ArpPacketReport packet : report.packets()) {
                    insertBatch
                            .bind("uuid", UUID.randomUUID())
                            .bind("tap_uuid", tapUuid)
                            .bind("ethernet_source_mac", packet.ethernetSourceMac())
                            .bind("ethernet_destination_mac", packet.ethernetDestinationMac())
                            .bind("hardware_type", packet.hardwareType())
                            .bind("protocol_type", packet.protocolType())
                            .bind("operation", packet.operation())
                            .bind("arp_sender_mac", packet.arpSenderMac())
                            .bind("arp_sender_address", packet.arpSenderAddress())
                            .bind("arp_target_mac", packet.arpTargetMac())
                            .bind("arp_target_address", packet.arpTargetAddress())
                            .bind("size", packet.size())
                            .bind("timestamp", packet.timestamp())
                            .bind("created_at", timestamp)
                            .add();
                }

                insertBatch.execute();

                List<AssetManager.NewAsset> created;
                try (Timer.Context ignored1 = assetRegistrationTimer.time()) {
                    created = registerAssets(handle, tap.get(), timestamp, report.packets());
                }

                AssetProfileBatch profile = new AssetProfileBatch(
                        tap.get(), tablesService.getNzyme().getEthernet().internalAddresses().ofTap(tap.get())
                );
                for (ArpPacketReport packet : report.packets()) {
                    profile.activity(packet.ethernetSourceMac(), packet.timestamp(),
                            AssetProfileBatch.ActivityKind.ARP, 1, 0, 0);
                    profile.tap(packet.ethernetSourceMac(), packet.timestamp(), 1);
                }
                profile.flush(handle);

                return created;
            });

            tablesService.getNzyme().getAssetsManager().onNewAssets(tap.get(), newAssets);
        }
    }

    private List<AssetManager.NewAsset> registerAssets(Handle handle, Tap tap, DateTime timestamp, List<ArpPacketReport> conversations) {
        // Aggregate sources to avoid updating same asset over and over again.

        Map<String, AssetInformation> assets = Maps.newHashMap();
        for (ArpPacketReport conversation : conversations) {
            if (conversation.ethernetSourceMac() == null || conversation.ethernetSourceMac().equals("00:00:00:00:00:00")) {
                continue;
            }

            AssetInformation existingAsset = assets.get(conversation.ethernetSourceMac());
            if (existingAsset != null) {
                // We have already seen this asset. Update timestamps.
                DateTime firstSeen;
                DateTime lastSeen;

                if (conversation.timestamp().isBefore(existingAsset.firstSeen())) {
                    firstSeen = conversation.timestamp();
                } else {
                    firstSeen = existingAsset.firstSeen();
                }

                if (conversation.timestamp().isAfter(existingAsset.lastSeen())) {
                    lastSeen = conversation.timestamp();
                } else {
                    lastSeen = existingAsset.lastSeen();
                }

                assets.put(
                        conversation.ethernetSourceMac(),
                        AssetInformation.create(conversation.ethernetSourceMac(), firstSeen, lastSeen)
                );
            } else {
                // Not seen before.
                assets.put(conversation.ethernetSourceMac(), AssetInformation.create(
                        conversation.ethernetSourceMac(), conversation.timestamp(), conversation.timestamp()
                ));
            }
        }

        // In the order of the MAC addresses, like every table does it, so that the reports of two taps that are
        // stored at the same time do not wait for each other's rows.
        List<AssetInformation> ordered = Lists.newArrayList(assets.values());
        ordered.sort(Comparator.comparing(AssetInformation::mac));

        List<AssetManager.NewAsset> created = Lists.newArrayList();
        for (AssetInformation assetInfo : ordered) {
            tablesService.getNzyme().getAssetsManager()
                    .upsertSeen(handle, tap, assetInfo.mac(), assetInfo.firstSeen(), assetInfo.lastSeen(), AssetManager.SeenBy.ARP)
                    .ifPresent(created::add);
        }

        return created;
    }

    @Override
    public void retentionClean() {
        // NOOP. Remove from plugin APIs if there remains no use. Database cleaned by category/tenant independently.
    }
}