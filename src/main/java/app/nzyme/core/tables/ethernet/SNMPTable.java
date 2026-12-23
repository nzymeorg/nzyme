package app.nzyme.core.tables.ethernet;

import app.nzyme.core.ethernet.snmp.SNMP;
import app.nzyme.core.rest.resources.taps.reports.tables.snmp.SnmpPairReport;
import app.nzyme.core.rest.resources.taps.reports.tables.snmp.SnmpReport;
import app.nzyme.core.tables.DataTable;
import app.nzyme.core.tables.TablesService;
import app.nzyme.core.util.MetricNames;
import com.codahale.metrics.Timer;
import com.google.common.hash.Hashing;
import com.google.common.net.InetAddresses;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.joda.time.DateTime;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

import static app.nzyme.core.tables.ethernet.RemoteSessionReportValues.*;

public class SNMPTable implements DataTable {

    private static final Set<String> VERSIONS = Set.of("1", "2c", "3");
    private static final Set<String> COMMUNITY_TYPES = Set.of("Default", "Custom");
    private static final String NO_MAC = "00:00:00:00:00:00";
    private static final Set<String> SECURITY_LEVELS = Set.of("noAuthNoPriv", "authNoPriv", "authPriv");

    private static final Pattern MAC = Pattern.compile("[0-9A-F]{2}(:[0-9A-F]{2}){5}");
    private static final Pattern ENGINE_ID = Pattern.compile("[0-9a-f]{2,64}");

    // What a tap can count in the ten seconds of one report, with room to spare.
    private static final long MAX_COUNT = 100_000_000L;

    private static final Logger LOG = LogManager.getLogger(SNMPTable.class);

    private final TablesService tablesService;
    private final Timer totalReportTimer;

    public SNMPTable(TablesService tablesService) {
        this.tablesService = tablesService;
        this.totalReportTimer = tablesService.getNzyme().getMetrics()
                .timer(MetricNames.SNMP_TOTAL_REPORT_PROCESSING_TIMER);
    }

    public void handleReport(UUID tapUuid, DateTime timestamp, SnmpReport report) {
        List<SnmpPairReport> pairs = limited(report.pairs(), "SNMP pairs", tapUuid, LOG);
        if (pairs.isEmpty()) {
            return;
        }

        try(Timer.Context ignored = totalReportTimer.time()) {
            tablesService.getNzyme().getDatabase().useTransaction(handle ->
                    writePairs(handle, tapUuid, pairs));
        }
    }

    /*
     * A row holds what one tap counted between one manager and one agent in one minute. Reports add to it, and a
     * report that arrives late adds to the minute its messages were seen in.
     */
    private void writePairs(Handle handle, UUID tapUuid, List<SnmpPairReport> pairs) {
        // Two reports of one tap can be written at the same time. In key order they do not wait for each other.
        Map<String, Row> rows = new TreeMap<>();
        for (SnmpPairReport pair : pairs) {
            Row row = pair == null ? null : Row.of(pair);
            if (row != null) {
                rows.merge(row.pairKey() + row.bucket().getMillis(), row, Row::plus);
            }
        }

        PreparedBatch batch = handle.prepareBatch("INSERT INTO snmp_pairs(tap_uuid, pair_key, bucket, " +
                "manager_address, manager_mac, agent_address, agent_mac, version, community_type, community, " +
                "user_name, security_level, engine_id, system_name, system_description, read_requests, " +
                "write_requests, responses, error_responses, notifications, messages, bytes_count, first_seen, " +
                "last_seen) VALUES(:tap_uuid, :pair_key, :bucket, :manager_address::inet, :manager_mac, " +
                ":agent_address::inet, :agent_mac, :version, :community_type, :community, :user_name, " +
                ":security_level, :engine_id, :system_name, :system_description, :read_requests, :write_requests, " +
                ":responses, :error_responses, :notifications, :messages, :bytes_count, :first_seen, :last_seen) " +
                "ON CONFLICT (tap_uuid, pair_key, bucket) DO UPDATE SET " +
                "manager_mac = COALESCE(snmp_pairs.manager_mac, EXCLUDED.manager_mac), " +
                "agent_mac = COALESCE(snmp_pairs.agent_mac, EXCLUDED.agent_mac), " +
                "engine_id = COALESCE(EXCLUDED.engine_id, snmp_pairs.engine_id), " +
                "system_name = COALESCE(EXCLUDED.system_name, snmp_pairs.system_name), " +
                "system_description = COALESCE(EXCLUDED.system_description, snmp_pairs.system_description), " +
                "read_requests = snmp_pairs.read_requests + EXCLUDED.read_requests, " +
                "write_requests = snmp_pairs.write_requests + EXCLUDED.write_requests, " +
                "responses = snmp_pairs.responses + EXCLUDED.responses, " +
                "error_responses = snmp_pairs.error_responses + EXCLUDED.error_responses, " +
                "notifications = snmp_pairs.notifications + EXCLUDED.notifications, " +
                "messages = snmp_pairs.messages + EXCLUDED.messages, " +
                "bytes_count = snmp_pairs.bytes_count + EXCLUDED.bytes_count, " +
                "first_seen = LEAST(snmp_pairs.first_seen, EXCLUDED.first_seen), " +
                "last_seen = GREATEST(snmp_pairs.last_seen, EXCLUDED.last_seen)");

        for (Row row : rows.values()) {
            batch
                    .bind("tap_uuid", tapUuid)
                    .bind("pair_key", row.pairKey())
                    .bind("bucket", row.bucket())
                    .bind("manager_address", row.managerAddress())
                    .bind("manager_mac", row.managerMac())
                    .bind("agent_address", row.agentAddress())
                    .bind("agent_mac", row.agentMac())
                    .bind("version", row.version())
                    .bind("community_type", row.communityType())
                    .bind("community", row.community())
                    .bind("user_name", row.userName())
                    .bind("security_level", row.securityLevel())
                    .bind("engine_id", row.engineId())
                    .bind("system_name", row.systemName())
                    .bind("system_description", row.systemDescription())
                    .bind("read_requests", row.readRequests())
                    .bind("write_requests", row.writeRequests())
                    .bind("responses", row.responses())
                    .bind("error_responses", row.errorResponses())
                    .bind("notifications", row.notifications())
                    .bind("messages", row.messages())
                    .bind("bytes_count", row.bytes())
                    .bind("first_seen", row.firstSeen())
                    .bind("last_seen", row.lastSeen())
                    .add();
        }

        batch.execute();
    }

    private record Row(String pairKey, DateTime bucket, String managerAddress, @Nullable String managerMac,
                       String agentAddress, @Nullable String agentMac, String version, @Nullable String communityType,
                       @Nullable String community, @Nullable String userName, @Nullable String securityLevel,
                       @Nullable String engineId, @Nullable String systemName, @Nullable String systemDescription,
                       long readRequests, long writeRequests, long responses, long errorResponses,
                       long notifications, long messages, long bytes, DateTime firstSeen, DateTime lastSeen) {

        @Nullable
        static Row of(SnmpPairReport pair) {
            if (!address(pair.managerAddress()) || !address(pair.agentAddress())
                    || pair.version() == null || !VERSIONS.contains(pair.version())
                    || !time(pair.firstSeen()) || !time(pair.lastSeen())
                    || pair.lastSeen().isBefore(pair.firstSeen())) {
                return null;
            }

            boolean communityBased = !pair.version().equals("3");
            String communityType = communityBased ? oneOf(pair.communityType(), COMMUNITY_TYPES, "Custom") : null;

            // Addresses in one notation, so that every tap arrives at the same key for a pair.
            String managerAddress = InetAddresses.toAddrString(InetAddresses.forString(pair.managerAddress()));
            String agentAddress = InetAddresses.toAddrString(InetAddresses.forString(pair.agentAddress()));
            // A community that is none of the well-known ones is a password, whatever the tap calls it.
            String community = "Default".equals(communityType) ? text(pair.community()) : null;
            if (communityBased && (community == null || !SNMP.DEFAULT_COMMUNITIES.contains(community))) {
                communityType = "Custom";
                community = null;
            }
            String userName = communityBased ? null : text(pair.userName());
            String securityLevel = communityBased ? null : oneOf(pair.securityLevel(), SECURITY_LEVELS, null);

            String pairKey = Hashing.sha256().hashString(String.join("\n", managerAddress, agentAddress,
                    pair.version(), String.valueOf(communityType), String.valueOf(community),
                    String.valueOf(userName), String.valueOf(securityLevel)), StandardCharsets.UTF_8).toString();

            return new Row(pairKey, pair.firstSeen().minuteOfDay().roundFloorCopy(), managerAddress,
                    mac(pair.managerMac()), agentAddress, mac(pair.agentMac()), pair.version(), communityType,
                    community, userName, securityLevel,
                    pair.engineId() != null && ENGINE_ID.matcher(pair.engineId()).matches() ? pair.engineId() : null,
                    text(pair.systemName()), text(pair.systemDescription()), count(pair.readRequests()),
                    count(pair.writeRequests()), count(pair.responses()), count(pair.errorResponses()),
                    count(pair.notifications()), count(pair.messages()), count(pair.bytes()), pair.firstSeen(),
                    pair.lastSeen());
        }

        Row plus(Row other) {
            return new Row(pairKey, bucket, managerAddress, managerMac != null ? managerMac : other.managerMac,
                    agentAddress, agentMac != null ? agentMac : other.agentMac, version, communityType, community,
                    userName, securityLevel, other.engineId != null ? other.engineId : engineId,
                    other.systemName != null ? other.systemName : systemName,
                    other.systemDescription != null ? other.systemDescription : systemDescription,
                    readRequests + other.readRequests, writeRequests + other.writeRequests,
                    responses + other.responses, errorResponses + other.errorResponses,
                    notifications + other.notifications, messages + other.messages, bytes + other.bytes,
                    firstSeen.isBefore(other.firstSeen) ? firstSeen : other.firstSeen,
                    lastSeen.isAfter(other.lastSeen) ? lastSeen : other.lastSeen);
        }

        @Nullable
        private static String mac(@Nullable String mac) {
            if (mac == null) {
                return null;
            }

            // Loopback traffic has no hardware addresses, and the tap reports them as zeros.
            String upper = mac.toUpperCase();
            return MAC.matcher(upper).matches() && !upper.equals(NO_MAC) ? upper : null;
        }

        private static long count(long count) {
            return Math.max(0, Math.min(count, MAX_COUNT));
        }

    }

    @Override
    public void retentionClean() {
        // NOOP. Remove from plugin APIs if there remains no use. Database cleaned by category/tenant independently.
    }

}
