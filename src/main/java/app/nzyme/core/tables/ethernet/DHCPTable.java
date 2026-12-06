package app.nzyme.core.tables.ethernet;

import app.nzyme.core.taps.intake.ReportIntake;
import com.google.common.collect.Lists;
import app.nzyme.core.util.Tools;
import com.google.common.net.InetAddresses;
import com.google.common.base.Joiner;

import app.nzyme.core.assets.AssetManager;
import app.nzyme.core.assets.profile.AssetProfileBatch;
import app.nzyme.core.assets.profile.AssetAttributeDimension;
import app.nzyme.core.assets.profile.AssetRole;
import app.nzyme.core.assets.db.AssetEntry;
import app.nzyme.core.detection.alerts.AlertOrigin;
import app.nzyme.core.detection.alerts.DetectionType;
import app.nzyme.core.ethernet.dhcp.DHCPFingerprint;
import app.nzyme.core.ethernet.dhcp.DHCPFingerprintExclusionMatcher;
import app.nzyme.core.ethernet.dhcp.DHCPFingerprintExclusions;
import app.nzyme.core.ethernet.dhcp.db.DHCPFingerprintExclusionEntry;
import app.nzyme.core.ethernet.dhcp.db.DHCPServerResponseEntry;
import app.nzyme.core.ethernet.dhcp.db.DHCPServerResponses;
import app.nzyme.core.rest.resources.taps.reports.tables.dhcp.DhcpTransactionsReport;
import app.nzyme.core.rest.resources.taps.reports.tables.dhcp.Dhcpv4ServerResponseReport;
import app.nzyme.core.rest.resources.taps.reports.tables.dhcp.Dhcpv4TransactionReport;
import app.nzyme.core.rest.resources.taps.reports.tables.dhcp.Dhcpv6ServerResponseReport;
import app.nzyme.core.rest.resources.taps.reports.tables.dhcp.Dhcpv6TransactionReport;
import app.nzyme.core.tables.DataTable;
import app.nzyme.core.tables.TablesService;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.util.MetricNames;
import app.nzyme.plugin.Subsystem;
import com.codahale.metrics.Timer;
import jakarta.annotation.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.datatype.joda.JodaModule;
import com.google.common.collect.Maps;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.Update;
import org.joda.time.DateTime;

import java.sql.Types;
import java.util.*;

public class DHCPTable implements DataTable {

    private static final Logger LOG = LogManager.getLogger(DHCPTable.class);

    // What a tap reports at most.
    private static final int MAX_TRANSACTIONS_PER_REPORT = 20_000;
    private static final int MAX_LIST_ENTRIES = 64;
    // A DUID has at most 130 bytes and is reported as hex.
    private static final int MAX_DUID_LENGTH = 260;

    private static final Set<String> V6_TRANSACTION_TYPES = Set.of(
            "Initial", "Renew", "Rebind", "Confirm", "Release", "Decline", "Inform"
    );

    private final Timer totalReportTimer;
    private final Timer transactionsV4ReportTimer;
    private final Timer transactionsV6ReportTimer;
    private final Timer assetRegistrationTimer;

    private final TablesService tablesService;

    private final ObjectMapper om;

    public DHCPTable(TablesService tablesService) {
        this.tablesService = tablesService;

        this.totalReportTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.DHCP_TOTAL_REPORT_PROCESSING_TIMER);
        this.transactionsV4ReportTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.DHCP_TRANSACTIONS_FOUR_REPORT_PROCESSING_TIMER);
        this.transactionsV6ReportTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.DHCP_TRANSACTIONS_SIX_REPORT_PROCESSING_TIMER);
        this.assetRegistrationTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.DHCP_ASSET_REGISTRATION_PROCESSING_TIMER);

        this.om = JsonMapper.builder()
                .addModule(new JodaModule())
                .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
                .build();
    }

    public void handleReport(UUID tapUuid, DateTime timestamp, DhcpTransactionsReport report) {
        try (Timer.Context ignored1 = totalReportTimer.time()) {
            Optional<Tap> tap = tablesService.getNzyme().getTapManager().findTap(tapUuid);
            if (tap.isEmpty()) {
                throw new RuntimeException("Reporting tap [" + tapUuid + "] not found. Not processing report.");
            }

            List<Dhcpv4TransactionReport> four = report.four().size() > MAX_TRANSACTIONS_PER_REPORT
                    ? report.four().subList(0, MAX_TRANSACTIONS_PER_REPORT) : report.four();

            List<AssetManager.NewAsset> newAssets = tablesService.getNzyme().getDatabase().inTransaction(handle -> {
                try (Timer.Context ignored2 = transactionsV4ReportTimer.time()) {
                    writeV4Transactions(handle, tap.get(), timestamp, four);
                }

                try (Timer.Context ignored2 = transactionsV6ReportTimer.time()) {
                    writeV6Transactions(handle, tap.get(), timestamp, report.six());
                }

                List<AssetManager.NewAsset> created = Lists.newArrayList();
                try (Timer.Context ignored3 = assetRegistrationTimer.time()) {
                    created.addAll(registerAssets(handle, tap.get(), four, report.six()));
                }

                AssetProfileBatch profile = new AssetProfileBatch(
                        tap.get(), tablesService.getNzyme().getEthernet().internalAddresses().ofTap(tap.get())
                );
                collectAssetProfiles(profile, four);
                collectV6AssetProfiles(profile, report.six());
                profile.flush(handle);

                return created;
            });

            tablesService.getNzyme().getAssetsManager().onNewAssets(tap.get(), newAssets);
        }
    }

    private void writeV4Transactions(Handle handle, Tap tap, DateTime reportedAt, List<Dhcpv4TransactionReport> txs) {
        for (Dhcpv4TransactionReport tx : txs) {
            String additionalClientMacs;
            String additionalServerMacs;
            String offeredIpAddresses;
            String options;
            String additionalOptions;
            String additionalFingerprints;
            String additionalVendorClasses;
            String timestamps;
            String notes;
            String serverResponses;
            String parameterRequestList;

            try {
                additionalClientMacs = om.writeValueAsString(limited(tx.additionalClientMacs()));
                additionalServerMacs = om.writeValueAsString(limited(tx.additionalServerMacs()));
                offeredIpAddresses = om.writeValueAsString(limited(tx.offeredIpAddresses()));
                options = om.writeValueAsString(tx.options());
                additionalOptions = om.writeValueAsString(limited(tx.additionalOptions()));
                timestamps = om.writeValueAsString(tx.timestamps());
                additionalFingerprints = "[]";
                additionalVendorClasses = om.writeValueAsString(tx.additionalVendorClasses());
                notes = om.writeValueAsString(tx.notes());
                parameterRequestList = tx.parameterRequestList() == null
                        ? null : om.writeValueAsString(tx.parameterRequestList());
                serverResponses = DHCPServerResponses.toJson(limited(tx.serverResponses()).stream()
                        .map(r -> DHCPServerResponseEntry.create(r.messageType(), r.serverMac(), r.serverAddress(),
                                r.serverIdentifier(), r.offeredAddress(), r.subnetMask(), r.routers(), r.dnsServers(),
                                r.domainName(), r.leaseTimeSeconds(), r.count(), r.firstSeen(), r.lastSeen()))
                        .toList());
            } catch (JacksonException e) {
                LOG.error("Could not serialize DHCP transaction data. Skipping transaction.", e);
                continue;
            }

            Optional<String> fingerprint = new DHCPFingerprint(tx.options(), tx.vendorClass()).generate();

            Optional<Long> existingTx;
            try {
                existingTx = handle.createQuery("SELECT id FROM dhcp_transactions " +
                                "WHERE transaction_id = :transaction_id AND first_packet = :first_packet " +
                                "AND tap_uuid = :tap_uuid AND ip_version = 4 AND is_complete = :is_complete")
                        .bind("transaction_id", tx.transactionId())
                        .bind("first_packet", tx.firstPacket())
                        .bind("tap_uuid", tap.uuid())
                        .bind("is_complete", false)
                        .mapTo(Long.class)
                        .findOne();
            } catch (IllegalStateException e) {
                LOG.error("Multiple existing DHCP transactions with transaction ID <{}> found. Skipping.",
                        tx.transactionId());
                continue;
            }

            if (existingTx.isEmpty()) {
                handle.createUpdate("INSERT INTO dhcp_transactions(uuid, tap_uuid, transaction_id, " +
                                "transaction_type, client_mac, additional_client_macs, server_mac, " +
                                "additional_server_macs, offered_ip_addresses, requested_ip_address, options, " +
                                "additional_options, fingerprint, additional_fingerprints, vendor_class, " +
                                "additional_vendor_classes, timestamps, first_packet, latest_packet, notes, " +
                                "server_responses, selected_server_address, parameter_request_list, " +
                                "client_identifier, hostname, fqdn, " +
                                "is_successful, is_complete, updated_at, created_at) VALUES(:uuid, :tap_uuid, " +
                                ":transaction_id, :transaction_type, :client_mac, :additional_client_macs::jsonb, " +
                                ":server_mac, :additional_server_macs::jsonb, :offered_ip_addresses::jsonb, " +
                                ":requested_ip_address::inet, :options::jsonb, :additional_options::jsonb, " +
                                ":fingerprint, :additional_fingerprints::jsonb, :vendor_class, " +
                                ":additional_vendor_classes::jsonb, :timestamps::jsonb, :first_packet, " +
                                ":latest_packet, :notes::jsonb, :server_responses::jsonb, " +
                                ":selected_server_address::inet, :parameter_request_list::jsonb, " +
                                ":client_identifier, :hostname, :fqdn, :is_successful, :is_complete, NOW(), :created_at)")
                        .bind("created_at", reportedAt)
                        .bind("uuid", UUID.randomUUID())
                        .bind("tap_uuid", tap.uuid())
                        .bind("transaction_id", tx.transactionId())
                        .bind("transaction_type", tx.transactionType())
                        .bind("client_mac", tx.clientMac())
                        .bind("additional_client_macs", additionalClientMacs)
                        .bind("server_mac", tx.serverMac())
                        .bind("additional_server_macs", additionalServerMacs)
                        .bind("offered_ip_addresses", offeredIpAddresses)
                        .bind("requested_ip_address", tx.requestedIpAddress())
                        .bind("options", options)
                        .bind("additional_options", additionalOptions)
                        .bind("fingerprint", fingerprint)
                        .bind("additional_fingerprints", additionalFingerprints)
                        .bind("vendor_class", tx.vendorClass())
                        .bind("additional_vendor_classes", additionalVendorClasses)
                        .bind("timestamps", timestamps)
                        .bind("first_packet", tx.firstPacket())
                        .bind("latest_packet", tx.latestPacket())
                        .bind("notes", notes)
                        .bind("server_responses", serverResponses)
                        .bind("selected_server_address", tx.selectedServerAddress())
                        .bind("parameter_request_list", parameterRequestList)
                        .bind("client_identifier", tx.clientIdentifier())
                        .bind("hostname", tx.hostname())
                        .bind("fqdn", tx.fqdn())
                        .bind("is_successful", tx.successful())
                        .bind("is_complete", tx.complete())
                        .execute();
            } else {
                handle.createUpdate("UPDATE dhcp_transactions " +
                                "SET additional_client_macs = :additional_client_macs::jsonb, " +
                                "server_mac = :server_mac, additional_server_macs = :additional_server_macs::jsonb, " +
                                "offered_ip_addresses = :offered_ip_addresses::jsonb, " +
                                "requested_ip_address = :requested_ip_address::inet, options = :options::jsonb, " +
                                "additional_options = :additional_options::jsonb, " +
                                "fingerprint = :fingerprint, " +
                                "additional_fingerprints = :additional_fingerprints::jsonb, " +
                                "vendor_class = :vendor_class, " +
                                "additional_vendor_classes = :additional_vendor_classes::jsonb, " +
                                "timestamps = :timestamps::jsonb, " +
                                "latest_packet = :latest_packet, notes = :notes::jsonb, " +
                                "server_responses = :server_responses::jsonb, " +
                                "selected_server_address = :selected_server_address::inet, " +
                                "parameter_request_list = COALESCE(:parameter_request_list::jsonb, parameter_request_list), " +
                                "client_identifier = COALESCE(:client_identifier, client_identifier), " +
                                "hostname = COALESCE(:hostname, hostname), " +
                                "fqdn = COALESCE(:fqdn, fqdn), " +
                                "is_complete = :is_complete, " +
                                "is_successful = :is_successful, updated_at = NOW() WHERE id = :id")
                        .bind("id", existingTx.get())
                        .bind("additional_client_macs", additionalClientMacs)
                        .bind("server_mac", tx.serverMac())
                        .bind("additional_server_macs", additionalServerMacs)
                        .bind("offered_ip_addresses", offeredIpAddresses)
                        .bind("requested_ip_address", tx.requestedIpAddress())
                        .bind("options", options)
                        .bind("additional_options", additionalOptions)
                        .bind("fingerprint", fingerprint)
                        .bind("additional_fingerprints", additionalFingerprints)
                        .bind("vendor_class", tx.vendorClass())
                        .bind("additional_vendor_classes", additionalVendorClasses)
                        .bind("timestamps", timestamps)
                        .bind("latest_packet", tx.latestPacket())
                        .bind("notes", notes)
                        .bind("server_responses", serverResponses)
                        .bind("selected_server_address", tx.selectedServerAddress())
                        .bind("parameter_request_list", parameterRequestList)
                        .bind("client_identifier", tx.clientIdentifier())
                        .bind("hostname", tx.hostname())
                        .bind("fqdn", tx.fqdn())
                        .bind("is_successful", tx.successful())
                        .bind("is_complete", tx.complete())
                        .execute();
            }
        }
    }

    // A server response is stored in the shape of a DHCPv4 one: the DUID as server identifier, the first address as
    // offered address and its lifetime as lease time.
    private void writeV6Transactions(Handle handle, Tap tap, DateTime reportedAt, List<Dhcpv6TransactionReport> txs) {
        int written = 0;
        for (Dhcpv6TransactionReport tx : txs) {
            if (written >= MAX_TRANSACTIONS_PER_REPORT) {
                LOG.warn("DHCP report of tap [{}] has more than {} DHCPv6 transactions. Skipping the rest.",
                        tap.uuid(), MAX_TRANSACTIONS_PER_REPORT);
                break;
            }

            if (!V6_TRANSACTION_TYPES.contains(tx.transactionType()) || !Tools.isValidMacAddress(tx.clientMac())) {
                continue;
            }

            String serverResponses = DHCPServerResponses.toJson(tx.serverResponses().stream()
                    .limit(MAX_LIST_ENTRIES)
                    .map(r -> DHCPServerResponseEntry.create(
                            r.messageType(),
                            r.serverMac(),
                            address(r.serverAddress()),
                            r.serverDuid(),
                            r.addresses().isEmpty() ? null : address(r.addresses().get(0).address()),
                            null,
                            List.of(),
                            limited(r.dnsServers()).stream().filter(InetAddresses::isInetAddress).toList(),
                            r.domainSearchList().isEmpty() ? null : String.join(", ", limited(r.domainSearchList())),
                            r.addresses().isEmpty() ? null : r.addresses().get(0).validLifetime(),
                            r.count(),
                            r.firstSeen(),
                            r.lastSeen()))
                    .toList());

            Optional<String> fingerprint = new DHCPFingerprint(tx.optionRequestList(), tx.vendorClass()).generate();

            Optional<Long> existingTx;
            try {
                existingTx = handle.createQuery("SELECT id FROM dhcp_transactions " +
                                "WHERE transaction_id = :transaction_id AND first_packet = :first_packet " +
                                "AND tap_uuid = :tap_uuid AND ip_version = 6 AND is_complete = false")
                        .bind("transaction_id", tx.transactionId())
                        .bind("first_packet", tx.firstPacket())
                        .bind("tap_uuid", tap.uuid())
                        .mapTo(Long.class)
                        .findOne();
            } catch (IllegalStateException e) {
                LOG.error("Multiple existing DHCPv6 transactions with transaction ID <{}> found. Skipping.",
                        tx.transactionId());
                continue;
            }

            String sql = existingTx.isEmpty()
                    ? "INSERT INTO dhcp_transactions(uuid, tap_uuid, ip_version, transaction_id, transaction_type, " +
                    "client_mac, additional_client_macs, server_mac, additional_server_macs, client_duid, " +
                    "server_duid, offered_ip_addresses, requested_ip_address, addresses, prefixes, options, " +
                    "additional_options, fingerprint, additional_fingerprints, vendor_class, " +
                    "additional_vendor_classes, timestamps, first_packet, latest_packet, notes, server_responses, " +
                    "selected_server_address, parameter_request_list, fqdn, is_successful, is_complete, updated_at, " +
                    "created_at) VALUES(:uuid, :tap_uuid, 6, :transaction_id, :transaction_type, :client_mac, " +
                    ":additional_client_macs::jsonb, :server_mac, :additional_server_macs::jsonb, :client_duid, " +
                    ":server_duid, :offered_ip_addresses::jsonb, :requested_ip_address::inet, :addresses::jsonb, " +
                    ":prefixes::jsonb, :options::jsonb, '[]'::jsonb, :fingerprint, '[]'::jsonb, :vendor_class, " +
                    "'[]'::jsonb, :timestamps::jsonb, :first_packet, :latest_packet, :notes::jsonb, " +
                    ":server_responses::jsonb, :selected_server_address::inet, :parameter_request_list::jsonb, " +
                    ":fqdn, :is_successful, :is_complete, NOW(), :created_at)"
                    : "UPDATE dhcp_transactions SET additional_client_macs = :additional_client_macs::jsonb, " +
                    "server_mac = :server_mac, additional_server_macs = :additional_server_macs::jsonb, " +
                    "server_duid = :server_duid, offered_ip_addresses = :offered_ip_addresses::jsonb, " +
                    "requested_ip_address = :requested_ip_address::inet, addresses = :addresses::jsonb, " +
                    "prefixes = :prefixes::jsonb, timestamps = :timestamps::jsonb, " +
                    "latest_packet = :latest_packet, notes = :notes::jsonb, " +
                    "server_responses = :server_responses::jsonb, " +
                    "selected_server_address = :selected_server_address::inet, " +
                    "fqdn = COALESCE(:fqdn, fqdn), is_complete = :is_complete, is_successful = :is_successful, " +
                    "updated_at = NOW() WHERE id = :id";

            Update update = handle.createUpdate(sql)
                    .bind("additional_client_macs", om.writeValueAsString(limited(tx.additionalClientMacs())))
                    .bind("server_mac", tx.serverMac())
                    .bind("additional_server_macs", om.writeValueAsString(limited(tx.additionalServerMacs())))
                    .bind("server_duid", tx.serverDuid())
                    .bind("offered_ip_addresses", om.writeValueAsString(limited(tx.offeredIpAddresses())))
                    .bind("requested_ip_address", address(tx.requestedIpAddress()))
                    .bind("addresses", om.writeValueAsString(limited(tx.addresses())))
                    .bind("prefixes", om.writeValueAsString(limited(tx.prefixes())))
                    .bind("timestamps", om.writeValueAsString(tx.timestamps()))
                    .bind("latest_packet", tx.latestPacket())
                    .bind("notes", om.writeValueAsString(limited(tx.notes())))
                    .bind("server_responses", serverResponses)
                    .bind("selected_server_address", address(tx.selectedServerAddress()))
                    .bind("fqdn", tx.fqdn())
                    .bind("is_successful", tx.successful())
                    .bind("is_complete", tx.complete());

            if (existingTx.isEmpty()) {
                update.bind("created_at", reportedAt)
                        .bind("uuid", UUID.randomUUID())
                        .bind("tap_uuid", tap.uuid())
                        .bind("transaction_id", tx.transactionId())
                        .bind("transaction_type", tx.transactionType())
                        .bind("client_mac", tx.clientMac())
                        .bind("client_duid", tx.clientDuid())
                        .bind("options", om.writeValueAsString(limited(tx.options())))
                        .bind("fingerprint", fingerprint)
                        .bind("vendor_class", tx.vendorClass())
                        .bind("first_packet", tx.firstPacket())
                        .bind("parameter_request_list", om.writeValueAsString(limited(tx.optionRequestList())));
            } else {
                update.bind("id", existingTx.get());
            }

            update.execute();
            written++;
        }
    }

    // Cast to an address in SQL, where anything else would fail the whole report.
    @Nullable
    private static String address(@Nullable String address) {
        return address != null && InetAddresses.isInetAddress(address) ? address : null;
    }

    private static <T> Collection<T> limited(Collection<T> values) {
        if (values == null) {
            return List.of();
        }

        return values.size() > MAX_LIST_ENTRIES ? values.stream().limit(MAX_LIST_ENTRIES).toList() : values;
    }

    /*
     * One statement per client, in the order of the MAC addresses, like every table registers assets: reports of two
     * taps that hear the same clients are stored at the same time and must not wait for each other's rows.
     */
    private List<AssetManager.NewAsset> registerAssets(Handle handle,
                                                       Tap tap,
                                                       List<Dhcpv4TransactionReport> four,
                                                       List<Dhcpv6TransactionReport> six) {
        Map<String, SeenClient> clients = new TreeMap<>();
        Map<String, Optional<AssetEntry>> known = new HashMap<>();
        Map<Long, Integer> exclusionMatches = new TreeMap<>();

        boolean fingerprintMonitoring = tablesService.getNzyme().getEthernet().dhcp()
                .fingerprintMonitoringEnabled(tap.organizationId(), tap.tenantId());

        Map<DHCPFingerprintExclusionEntry, DHCPFingerprintExclusionMatcher> exclusions = null;

        for (Dhcpv4TransactionReport tx : four) {
            if (tx.clientMac().equals("00:00:00:00:00:00")) {
                continue;
            }

            SeenClient client = clients.computeIfAbsent(tx.clientMac(), SeenClient::new);
            client.seen(tx.firstPacket(), tx.latestPacket());

            // Fingerprints are only filled in, so that one a user accepted is not written back.
            new DHCPFingerprint(tx.options(), tx.vendorClass()).generate()
                    .ifPresent(fp -> client.setFingerprintIfAbsent(tx.transactionType(), fp));

            Optional<AssetEntry> asset = known.computeIfAbsent(tx.clientMac(), mac -> tablesService.getNzyme()
                    .getAssetsManager().findAssetByMac(mac, tap.organizationId(), tap.tenantId()));

            if (asset.isPresent() && fingerprintMonitoring && fingerprintChanged(asset.get(), tx)) {
                if (exclusions == null) {
                    exclusions = tablesService.getNzyme().getEthernet().dhcp().fingerprintExclusions()
                            .compileEnabled(handle, tap.organizationId(), tap.tenantId());
                }

                DHCPFingerprintExclusionEntry exclusion = DHCPFingerprintExclusions
                        .findMatching(exclusions, tx.clientMac(), tx.transactionType());
                if (exclusion == null) {
                    AssetEntry before = asset.get();
                    ReportIntake.afterStored(() -> raiseFingerprintAlert(tap, before, tx));
                } else {
                    exclusionMatches.merge(exclusion.id(), 1, Integer::sum);
                }
            }
        }

        int count = 0;
        for (Dhcpv6TransactionReport tx : six) {
            if (count++ >= MAX_TRANSACTIONS_PER_REPORT) {
                break;
            }

            if (!isFromClientItself(tx)) {
                continue;
            }

            clients.computeIfAbsent(tx.clientMac(), SeenClient::new).seen(tx.firstPacket(), tx.latestPacket());
        }

        List<AssetManager.NewAsset> created = Lists.newArrayList();
        for (SeenClient client : clients.values()) {
            if (client.firstSeen() == null || client.lastSeen() == null) {
                continue;
            }

            UUID uuid = UUID.randomUUID();
            boolean inserted = handle.createQuery("INSERT INTO assets(uuid, organization_id, tenant_id, " +
                            "mac, dhcp_fingerprint_initial, dhcp_fingerprint_renew, dhcp_fingerprint_reboot, " +
                            "dhcp_fingerprint_rebind, first_seen, last_seen, seen_dhcp, updated_at, created_at) " +
                            "VALUES(:uuid, :organization_id, :tenant_id, :mac, :dhcp_fingerprint_initial, " +
                            ":dhcp_fingerprint_renew, :dhcp_fingerprint_reboot, :dhcp_fingerprint_rebind, " +
                            ":first_seen, :last_seen, true, NOW(), NOW()) " +
                            "ON CONFLICT (mac, organization_id, tenant_id) DO UPDATE SET " +
                            "first_seen = LEAST(assets.first_seen, EXCLUDED.first_seen), " +
                            "last_seen = GREATEST(assets.last_seen, EXCLUDED.last_seen), " +
                            "dhcp_fingerprint_initial = COALESCE(assets.dhcp_fingerprint_initial, EXCLUDED.dhcp_fingerprint_initial), " +
                            "dhcp_fingerprint_renew = COALESCE(assets.dhcp_fingerprint_renew, EXCLUDED.dhcp_fingerprint_renew), " +
                            "dhcp_fingerprint_reboot = COALESCE(assets.dhcp_fingerprint_reboot, EXCLUDED.dhcp_fingerprint_reboot), " +
                            "dhcp_fingerprint_rebind = COALESCE(assets.dhcp_fingerprint_rebind, EXCLUDED.dhcp_fingerprint_rebind), " +
                            "seen_dhcp = true, updated_at = NOW() " +
                            "RETURNING (xmax = 0) AS inserted")
                    .bind("uuid", uuid)
                    .bind("organization_id", tap.organizationId())
                    .bind("tenant_id", tap.tenantId())
                    .bind("mac", client.mac())
                    .bind("first_seen", AssetManager.withinWhatATapCanReport(client.firstSeen()))
                    .bind("last_seen", AssetManager.withinWhatATapCanReport(client.lastSeen()))
                    .bind("dhcp_fingerprint_initial", client.fingerprintInitial())
                    .bind("dhcp_fingerprint_renew", client.fingerprintRenew())
                    .bind("dhcp_fingerprint_reboot", client.fingerprintReboot())
                    .bind("dhcp_fingerprint_rebind", client.fingerprintRebind())
                    .mapTo(Boolean.class)
                    .one();

            if (inserted) {
                created.add(new AssetManager.NewAsset(uuid, client.mac()));
            }
        }

        // After the assets and in the order of their IDs, for the same reason.
        for (Map.Entry<Long, Integer> match : exclusionMatches.entrySet()) {
            for (int i = 0; i < match.getValue(); i++) {
                tablesService.getNzyme().getEthernet().dhcp().fingerprintExclusions().recordMatch(handle, match.getKey());
            }
        }

        return created;
    }

    private void collectAssetProfiles(AssetProfileBatch profile, List<Dhcpv4TransactionReport> txs) {
        for (Dhcpv4TransactionReport tx : txs) {
            DateTime timestamp = tx.latestPacket() != null ? tx.latestPacket() : tx.firstPacket();

            profile.activity(tx.clientMac(), timestamp, AssetProfileBatch.ActivityKind.DHCP, 1, 0, 0);
            profile.tap(tx.clientMac(), timestamp, 1);

            new DHCPFingerprint(tx.options(), tx.vendorClass()).generate().ifPresent(fp ->
                    profile.attribute(tx.clientMac(), AssetAttributeDimension.DHCP_FINGERPRINT, fp, timestamp));
            profile.attribute(tx.clientMac(), AssetAttributeDimension.DHCP_VENDOR_CLASS, tx.vendorClass(), timestamp);
            if (tx.parameterRequestList() != null && !tx.parameterRequestList().isEmpty()) {
                profile.attribute(tx.clientMac(), AssetAttributeDimension.DHCP_PARAMETER_REQUEST_LIST,
                        Joiner.on(",").join(tx.parameterRequestList()), timestamp);
            }
            profile.attribute(tx.clientMac(), AssetAttributeDimension.DHCP_CLIENT_IDENTIFIER, tx.clientIdentifier(), timestamp);

            String server = tx.selectedServerAddress() != null ? tx.selectedServerAddress() : tx.serverMac();
            profile.attribute(tx.clientMac(), AssetAttributeDimension.DHCP_SERVER, server, timestamp);

            if (AssetProfileBatch.isUsableMac(tx.serverMac())) {
                profile.activity(tx.serverMac(), timestamp, AssetProfileBatch.ActivityKind.DHCP, 1, 0, 0);
                profile.tap(tx.serverMac(), timestamp, 1);
            }

            // By the server identifier of a response: a relay agent answers from its own MAC and address for a
            // server it does not run. An open transaction is reported again until it is complete and counts then.
            Set<String> servers = new HashSet<>();
            for (Dhcpv4ServerResponseReport response : limited(tx.serverResponses())) {
                if (servers.add(response.serverMac() + "|" + response.serverIdentifier())) {
                    profile.serverRole(response.serverMac(), response.serverIdentifier(), AssetRole.DHCP_SERVER,
                            timestamp, Boolean.TRUE.equals(tx.complete()) ? 1 : 0);
                }
            }
        }
    }

    // Behind a relay, the MAC address of the frame is the relay's.
    private static boolean isFromClientItself(Dhcpv6TransactionReport tx) {
        return V6_TRANSACTION_TYPES.contains(tx.transactionType()) && Tools.isValidMacAddress(tx.clientMac())
                && !tx.clientMac().equals("00:00:00:00:00:00") && !tx.notes().contains("Relayed");
    }

    private void collectV6AssetProfiles(AssetProfileBatch profile, List<Dhcpv6TransactionReport> txs) {
        int count = 0;
        for (Dhcpv6TransactionReport tx : txs) {
            if (count++ >= MAX_TRANSACTIONS_PER_REPORT) {
                break;
            }

            if (!isFromClientItself(tx)) {
                continue;
            }

            DateTime timestamp = tx.latestPacket() != null ? tx.latestPacket() : tx.firstPacket();

            profile.activity(tx.clientMac(), timestamp, AssetProfileBatch.ActivityKind.DHCP, 1, 0, 0);
            profile.tap(tx.clientMac(), timestamp, 1);

            new DHCPFingerprint(tx.optionRequestList(), tx.vendorClass()).generate().ifPresent(fp ->
                    profile.attribute(tx.clientMac(), AssetAttributeDimension.DHCP6_FINGERPRINT, fp, timestamp));
            if (tx.clientDuid() != null && tx.clientDuid().length() <= MAX_DUID_LENGTH) {
                profile.attribute(tx.clientMac(), AssetAttributeDimension.DHCP6_CLIENT_DUID, tx.clientDuid(), timestamp);
            }

            String server = address(tx.selectedServerAddress()) != null ? tx.selectedServerAddress() : tx.serverMac();
            profile.attribute(tx.clientMac(), AssetAttributeDimension.DHCP_SERVER, server, timestamp);

            if (AssetProfileBatch.isUsableMac(tx.serverMac())) {
                profile.activity(tx.serverMac(), timestamp, AssetProfileBatch.ActivityKind.DHCP, 1, 0, 0);
                profile.tap(tx.serverMac(), timestamp, 1);
            }

            Set<String> servers = new HashSet<>();
            for (Dhcpv6ServerResponseReport response : limited(tx.serverResponses())) {
                if (servers.add(response.serverMac() + "|" + response.serverAddress())) {
                    profile.serverRole(response.serverMac(), response.serverAddress(), AssetRole.DHCP_SERVER,
                            timestamp, tx.complete() ? 1 : 0);
                }
            }
        }
    }

    private boolean fingerprintChanged(AssetEntry asset, Dhcpv4TransactionReport tx) {
        Optional<String> fingerprint = new DHCPFingerprint(tx.options(), tx.vendorClass()).generate();
        String existingFingerprint = AssetManager.dhcpFingerprintOf(asset, tx.transactionType());

        return fingerprint.isPresent() && existingFingerprint != null && !fingerprint.get().equals(existingFingerprint);
    }

    private void raiseFingerprintAlert(Tap tap, AssetEntry asset, Dhcpv4TransactionReport tx) {
        Optional<String> fingerprint = new DHCPFingerprint(tx.options(), tx.vendorClass()).generate();
        String existingFingerprint = AssetManager.dhcpFingerprintOf(asset, tx.transactionType());

        if (fingerprint.isEmpty() || existingFingerprint == null) {
            return;
        }

        Map<String, String> attributes = Maps.newHashMap();
        attributes.put("asset_uuid", asset.uuid().toString());
        attributes.put("mac", tx.clientMac());
        attributes.put("transaction_type", tx.transactionType());
        attributes.put("existing_fingerprint", existingFingerprint);
        attributes.put("new_fingerprint", fingerprint.get());

        tablesService.getNzyme().getDetectionAlertService().raiseAlert(
                tap.organizationId(),
                tap.tenantId(),
                null,
                AlertOrigin.tap(tap.uuid()),
                DetectionType.ASSETS_DHCP_FINGERPRINT_NEW,
                Subsystem.ETHERNET,
                "MAC address \"" + tx.clientMac() + "\" is presenting new DHCP fingerprint " +
                        " \"" + fingerprint.get() + "\"",
                attributes,
                Set.of("asset_uuid", "new_fingerprint")
        );
    }

    @Override
    public void retentionClean() {
        // NOOP. Remove from plugin APIs if there remains no use. Database cleaned by category/tenant independently.
    }

    private static final class SeenClient {

        private final String mac;
        private DateTime firstSeen;
        private DateTime lastSeen;

        private String fingerprintInitial;
        private String fingerprintRenew;
        private String fingerprintReboot;
        private String fingerprintRebind;

        SeenClient(String mac) {
            this.mac = mac;
        }

        void seen(@Nullable DateTime first, @Nullable DateTime latest) {
            DateTime from = first != null ? first : latest;
            DateTime to = latest != null ? latest : first;

            if (from != null && (firstSeen == null || from.isBefore(firstSeen))) {
                firstSeen = from;
            }

            if (to != null && (lastSeen == null || to.isAfter(lastSeen))) {
                lastSeen = to;
            }
        }

        void setFingerprintIfAbsent(String transactionType, String fingerprint) {
            switch (transactionType) {
                case "Initial":
                    if (fingerprintInitial == null) fingerprintInitial = fingerprint;
                    break;
                case "Renew":
                    if (fingerprintRenew == null) fingerprintRenew = fingerprint;
                    break;
                case "Reboot":
                    if (fingerprintReboot == null) fingerprintReboot = fingerprint;
                    break;
                case "Rebind":
                    if (fingerprintRebind == null) fingerprintRebind = fingerprint;
                    break;
                default:
            }
        }

        String mac() {
            return mac;
        }

        DateTime firstSeen() {
            return firstSeen;
        }

        DateTime lastSeen() {
            return lastSeen;
        }

        String fingerprintInitial() {
            return fingerprintInitial;
        }

        String fingerprintRenew() {
            return fingerprintRenew;
        }

        String fingerprintReboot() {
            return fingerprintReboot;
        }

        String fingerprintRebind() {
            return fingerprintRebind;
        }
    }

}