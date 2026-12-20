package app.nzyme.core.dot11.advertisements;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.dot11.db.filters.Dot11AdvertisementAnomalyFilters;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.plugin.RegistryKey;
import com.google.common.collect.Maps;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.statement.SqlStatement;
import org.joda.time.DateTime;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class AdvertisementAnomalies {

    private final NzymeNode nzyme;

    public AdvertisementAnomalies(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public enum OrderColumn {

        ANOMALY_TYPE("anomaly_type"),
        BSSID("bssid"),
        SSID_COUNT("ssid_count"),
        FIRST_SEEN("first_seen"),
        LAST_SEEN("last_seen");

        private final String columnName;

        OrderColumn(String columnName) {
            this.columnName = columnName;
        }

        public String getColumnName() {
            return columnName;
        }
    }

    public record Anomaly(long id,
                          UUID uuid,
                          UUID tapUuid,
                          AdvertisementAnomalyType type,
                          @Nullable String bssid,
                          @Nullable Integer bssidCount,
                          @Nullable Integer fingerprintCount,
                          @Nullable BeaconSwarmRule detectionRule,
                          DateTime firstSeen,
                          DateTime lastSeen,
                          int ssidCount,
                          int requestedSsidCount,
                          int clientCount,
                          int peak,
                          int threshold,
                          long beaconFrames,
                          long probeResponseFrames,
                          long droppedSsidFrames,
                          List<String> sampleSsids) { }

    public record Ssid(String ssid,
                       DateTime firstSeen,
                       DateTime lastSeen,
                       long beaconFrames,
                       long probeResponseFrames,
                       DateTime firstAdvertised,
                       @Nullable List<String> requestedBy,
                       @Nullable Integer requestedByCount,
                       @Nullable List<String> bssids,
                       @Nullable String fingerprint,
                       @Nullable Integer signalStrengthMin,
                       @Nullable Integer signalStrengthMax,
                       @Nullable UUID monitoredNetworkUuid,
                       @Nullable Boolean isApproved) { }

    public record Client(String clientMac,
                         long answeredFrames,
                         List<String> answeredSsids,
                         List<String> requestedSsids,
                         long requestedSsidCount,
                         long txFrames,
                         long rxFrames,
                         long connectionFrames,
                         List<String> connectedSsids,
                         DateTime firstSeen,
                         DateTime lastSeen) { }

    public record FingerprintCount(String fingerprint, long networks, long bssids) { }

    public record TypeCount(AdvertisementAnomalyType type, long anomalies) { }

    public record HistogramBucket(DateTime bucket, AdvertisementAnomalyType type, long anomalies) { }

    public AdvertisementDetectionConfiguration getConfiguration(UUID organizationId, UUID tenantId) {
        return new AdvertisementDetectionConfiguration(
                booleanValue(AdvertisementDetectionRegistryKeys.MULTIPLE_SSIDS_ENABLED, organizationId, tenantId),
                intValue(AdvertisementDetectionRegistryKeys.MULTIPLE_SSIDS_MINIMUM_SSIDS, organizationId, tenantId),
                booleanValue(AdvertisementDetectionRegistryKeys.ALERT_ON_MULTIPLE_SSIDS, organizationId, tenantId),
                booleanValue(AdvertisementDetectionRegistryKeys.BEACON_SWARM_ENABLED, organizationId, tenantId),
                intValue(AdvertisementDetectionRegistryKeys.BEACON_SWARM_MINIMUM_NETWORKS_OF_ONE_FINGERPRINT,
                        organizationId, tenantId),
                intValue(AdvertisementDetectionRegistryKeys.BEACON_SWARM_MINIMUM_NETWORKS, organizationId, tenantId),
                intValue(AdvertisementDetectionRegistryKeys.BEACON_SWARM_MINIMUM_BSSIDS_OF_ONE_FINGERPRINT,
                        organizationId, tenantId),
                booleanValue(AdvertisementDetectionRegistryKeys.ALERT_ON_BEACON_SWARM, organizationId, tenantId)
        );
    }

    public boolean booleanValue(RegistryKey key, UUID organizationId, UUID tenantId) {
        return Boolean.parseBoolean(stringValue(key, organizationId, tenantId));
    }

    public int intValue(RegistryKey key, UUID organizationId, UUID tenantId) {
        try {
            return Integer.parseInt(stringValue(key, organizationId, tenantId));
        } catch (NumberFormatException e) {
            return Integer.parseInt(key.defaultValue().orElseThrow());
        }
    }

    private String stringValue(RegistryKey key, UUID organizationId, UUID tenantId) {
        return nzyme.getDatabaseCoreRegistry().getValue(key.key(), organizationId, tenantId)
                .orElse(key.defaultValue().orElseThrow());
    }

    private static final List<String> KNOWN_TYPES = Arrays.stream(AdvertisementAnomalyType.values())
            .map(Enum::name)
            .toList();

    private static final String SCOPE_SQL = "WHERE last_seen >= :tr_from AND first_seen <= :tr_to " +
            "AND tap_uuid IN (<taps>) AND anomaly_type IN (<known_types>) ";

    public List<Anomaly> findAll(TimeRange timeRange,
                                 Filters filters,
                                 @Nullable List<String> bssids,
                                 List<UUID> taps,
                                 OrderColumn orderColumn,
                                 OrderDirection orderDirection,
                                 int limit,
                                 int offset) {
        if (isEmpty(taps, bssids)) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new Dot11AdvertisementAnomalyFilters());

        return nzyme.getDatabase().withHandle(handle ->
                bindScope(handle.createQuery("SELECT * FROM dot11_advertisement_anomalies " + SCOPE_SQL +
                                filterFragment.whereSql() + " " + bssidRestriction(bssids) +
                                "ORDER BY <order_column> <order_direction> NULLS LAST, id DESC " +
                                "LIMIT :limit OFFSET :offset"), timeRange, taps, filterFragment, bssids)
                        .define("order_column", orderColumn.getColumnName())
                        .define("order_direction", orderDirection)
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .map((rs, ctx) -> anomaly(rs))
                        .list()
        );
    }

    public long count(TimeRange timeRange, Filters filters, @Nullable List<String> bssids, List<UUID> taps) {
        if (isEmpty(taps, bssids)) {
            return 0;
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new Dot11AdvertisementAnomalyFilters());

        return nzyme.getDatabase().withHandle(handle ->
                bindScope(handle.createQuery("SELECT COUNT(*) FROM dot11_advertisement_anomalies " + SCOPE_SQL +
                                filterFragment.whereSql() + " " + bssidRestriction(bssids)),
                        timeRange, taps, filterFragment, bssids)
                        .mapTo(Long.class)
                        .one()
        );
    }

    public List<TypeCount> countByType(TimeRange timeRange,
                                       Filters filters,
                                       @Nullable List<String> bssids,
                                       List<UUID> taps) {
        if (isEmpty(taps, bssids)) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new Dot11AdvertisementAnomalyFilters());

        return nzyme.getDatabase().withHandle(handle ->
                bindScope(handle.createQuery("SELECT anomaly_type, COUNT(*) AS anomalies " +
                                "FROM dot11_advertisement_anomalies " + SCOPE_SQL + filterFragment.whereSql() + " " +
                                bssidRestriction(bssids) + "GROUP BY anomaly_type ORDER BY anomalies DESC"),
                        timeRange, taps, filterFragment, bssids)
                        .map((rs, ctx) -> new TypeCount(
                                AdvertisementAnomalyType.valueOf(rs.getString("anomaly_type")),
                                rs.getLong("anomalies")
                        ))
                        .list()
        );
    }

    public List<HistogramBucket> histogram(TimeRange timeRange,
                                           Bucketing.BucketingConfiguration bucketing,
                                           Filters filters,
                                           @Nullable List<String> bssids,
                                           List<UUID> taps) {
        if (isEmpty(taps, bssids)) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new Dot11AdvertisementAnomalyFilters());

        return nzyme.getDatabase().withHandle(handle ->
                bindScope(handle.createQuery("SELECT DATE_TRUNC(:date_trunc, first_seen) AS bucket, " +
                                "anomaly_type, COUNT(*) AS anomalies FROM dot11_advertisement_anomalies " +
                                "WHERE first_seen >= :tr_from AND first_seen <= :tr_to AND last_seen >= :tr_from " +
                                "AND tap_uuid IN (<taps>) AND anomaly_type IN (<known_types>) " +
                                filterFragment.whereSql() + " " + bssidRestriction(bssids) +
                                "GROUP BY bucket, anomaly_type ORDER BY bucket DESC"),
                        timeRange, taps, filterFragment, bssids)
                        .bind("date_trunc", bucketing.type().getDateTruncName())
                        .map((rs, ctx) -> new HistogramBucket(
                                new DateTime(rs.getTimestamp("bucket")),
                                AdvertisementAnomalyType.valueOf(rs.getString("anomaly_type")),
                                rs.getLong("anomalies")
                        ))
                        .list()
        );
    }

    public Optional<Anomaly> findOne(UUID uuid, List<UUID> taps) {
        if (taps.isEmpty()) {
            return Optional.empty();
        }

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM dot11_advertisement_anomalies WHERE uuid = :uuid " +
                                "AND tap_uuid IN (<taps>) AND anomaly_type IN (<known_types>)")
                        .bind("uuid", uuid)
                        .bindList("taps", taps)
                        .bindList("known_types", KNOWN_TYPES)
                        .map((rs, ctx) -> anomaly(rs))
                        .findOne()
        );
    }

    public int delete(List<UUID> uuids, List<UUID> taps) {
        if (uuids.isEmpty() || taps.isEmpty()) {
            return 0;
        }

        return nzyme.getDatabase().withHandle(handle ->
                handle.createUpdate("DELETE FROM dot11_advertisement_anomalies WHERE uuid IN (<uuids>) " +
                                "AND tap_uuid IN (<taps>)")
                        .bindList("uuids", uuids)
                        .bindList("taps", taps)
                        .execute()
        );
    }

    public int delete(TimeRange timeRange, Filters filters, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new Dot11AdvertisementAnomalyFilters());

        return nzyme.getDatabase().withHandle(handle ->
                bindScope(handle.createUpdate("DELETE FROM dot11_advertisement_anomalies " + SCOPE_SQL +
                        filterFragment.whereSql()), timeRange, taps, filterFragment, null)
                        .execute()
        );
    }

    public List<Ssid> findSsids(long anomalyId, UUID organizationId, UUID tenantId, int limit, int offset) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT recorded.*, " +
                                "(SELECT monitored.uuid FROM dot11_monitored_networks AS monitored " +
                                "WHERE monitored.ssid = recorded.ssid AND monitored.organization_id = :organization_id " +
                                "AND monitored.tenant_id = :tenant_id ORDER BY monitored.id LIMIT 1) " +
                                "AS monitored_network_uuid, " +
                                "(SELECT BOOL_OR(known.is_approved) FROM dot11_known_networks AS known " +
                                "WHERE known.ssid = recorded.ssid AND known.organization_id = :organization_id " +
                                "AND known.tenant_id = :tenant_id) AS is_approved " +
                                "FROM dot11_advertisement_anomaly_ssids AS recorded " +
                                "WHERE recorded.anomaly_id = :anomaly_id " +
                                "ORDER BY recorded.first_seen ASC, recorded.ssid ASC LIMIT :limit OFFSET :offset")
                        .bind("anomaly_id", anomalyId)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .map((rs, ctx) -> {
                            String monitored = rs.getString("monitored_network_uuid");

                            return new Ssid(
                                    rs.getString("ssid"),
                                    new DateTime(rs.getTimestamp("first_seen")),
                                    new DateTime(rs.getTimestamp("last_seen")),
                                    rs.getLong("beacon_frames"),
                                    rs.getLong("proberesp_frames"),
                                    new DateTime(rs.getTimestamp("first_advertised")),
                                    strings(rs.getArray("requested_by")),
                                    rs.getObject("requested_by_count", Integer.class),
                                    strings(rs.getArray("bssids")),
                                    rs.getString("fingerprint"),
                                    rs.getObject("signal_strength_min", Integer.class),
                                    rs.getObject("signal_strength_max", Integer.class),
                                    monitored == null ? null : UUID.fromString(monitored),
                                    rs.getObject("is_approved", Boolean.class)
                            );
                        })
                        .list()
        );
    }

    public List<FingerprintCount> findFingerprints(long anomalyId, int limit) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT network.fingerprint, COUNT(DISTINCT network.ssid) AS networks, " +
                                "COUNT(DISTINCT member) AS bssids " +
                                "FROM dot11_advertisement_anomaly_ssids AS network " +
                                "LEFT JOIN LATERAL unnest(network.bssids) AS member ON true " +
                                "WHERE network.anomaly_id = :anomaly_id AND network.fingerprint IS NOT NULL " +
                                "GROUP BY network.fingerprint ORDER BY networks DESC, network.fingerprint ASC " +
                                "LIMIT :limit")
                        .bind("anomaly_id", anomalyId)
                        .bind("limit", limit)
                        .map((rs, ctx) -> new FingerprintCount(
                                rs.getString("fingerprint"), rs.getLong("networks"), rs.getLong("bssids")
                        ))
                        .list()
        );
    }

    public long countSsids(long anomalyId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM dot11_advertisement_anomaly_ssids " +
                                "WHERE anomaly_id = :anomaly_id")
                        .bind("anomaly_id", anomalyId)
                        .mapTo(Long.class)
                        .one()
        );
    }

    // Of the SSIDs a client asked for, those it was answered with come first, so that they are not the ones the limit
    // leaves out.
    public List<Client> findClients(long anomalyId, int limit, int offset) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT clients.*, ARRAY(SELECT recorded.ssid " +
                                "FROM dot11_advertisement_anomaly_ssids AS recorded " +
                                "WHERE recorded.anomaly_id = clients.anomaly_id " +
                                "AND clients.client_mac = ANY(recorded.requested_by) " +
                                "ORDER BY (recorded.ssid = ANY(clients.answered_ssids)) DESC, recorded.ssid " +
                                "LIMIT :ssids) AS requested_ssids, (SELECT COUNT(*) " +
                                "FROM dot11_advertisement_anomaly_ssids AS recorded " +
                                "WHERE recorded.anomaly_id = clients.anomaly_id " +
                                "AND clients.client_mac = ANY(recorded.requested_by)) AS requested_ssid_count " +
                                "FROM dot11_advertisement_anomaly_clients AS clients " +
                                "WHERE clients.anomaly_id = :anomaly_id " +
                                "ORDER BY (clients.tx_frames > 0 OR clients.connection_frames > 0) DESC, " +
                                "clients.connection_frames DESC, clients.answered_frames DESC, " +
                                "clients.client_mac ASC LIMIT :limit OFFSET :offset")
                        .bind("anomaly_id", anomalyId)
                        .bind("ssids", AdvertisementAnomalyDetector.MAX_ANSWERED_SSIDS)
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .map((rs, ctx) -> new Client(
                                rs.getString("client_mac"),
                                rs.getLong("answered_frames"),
                                strings(rs.getArray("answered_ssids")),
                                strings(rs.getArray("requested_ssids")),
                                rs.getLong("requested_ssid_count"),
                                rs.getLong("tx_frames"),
                                rs.getLong("rx_frames"),
                                rs.getLong("connection_frames"),
                                strings(rs.getArray("connected_ssids")),
                                new DateTime(rs.getTimestamp("first_seen")),
                                new DateTime(rs.getTimestamp("last_seen"))
                        ))
                        .list()
        );
    }

    public long countClients(long anomalyId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM dot11_advertisement_anomaly_clients " +
                                "WHERE anomaly_id = :anomaly_id")
                        .bind("anomaly_id", anomalyId)
                        .mapTo(Long.class)
                        .one()
        );
    }

    private static boolean isEmpty(List<UUID> taps, @Nullable List<String> bssids) {
        return taps.isEmpty() || (bssids != null && bssids.isEmpty());
    }

    private static String bssidRestriction(@Nullable List<String> bssids) {
        return bssids == null ? "" : "AND (bssid IN (<bssids>) OR (bssid IS NULL AND EXISTS (SELECT 1 " +
                "FROM dot11_advertisement_anomaly_ssids AS network " +
                "WHERE network.anomaly_id = dot11_advertisement_anomalies.id " +
                "AND network.bssids && CAST(ARRAY[<bssids>] AS text[])))) ";
    }

    private static <T extends SqlStatement<T>> T bindScope(T query,
                                                           TimeRange timeRange,
                                                           List<UUID> taps,
                                                           FilterSqlFragment filterFragment,
                                                           @Nullable List<String> bssids) {
        query.bind("tr_from", timeRange.from())
                .bind("tr_to", timeRange.to())
                .bindList("taps", taps)
                .bindList("known_types", KNOWN_TYPES)
                .bindMap(filterFragment.bindings());

        if (bssids != null) {
            query.bindList("bssids", bssids);
        }

        return query;
    }

    @Nullable
    private static List<String> strings(@Nullable Array array) throws SQLException {
        return array == null ? null : Arrays.asList((String[]) array.getArray());
    }

    private static Anomaly anomaly(ResultSet rs) throws SQLException {
        return new Anomaly(
                rs.getLong("id"),
                UUID.fromString(rs.getString("uuid")),
                UUID.fromString(rs.getString("tap_uuid")),
                AdvertisementAnomalyType.valueOf(rs.getString("anomaly_type")),
                rs.getString("bssid"),
                rs.getObject("bssid_count", Integer.class),
                rs.getObject("fingerprint_count", Integer.class),
                BeaconSwarmRule.of(rs.getString("detection_rule")),
                new DateTime(rs.getTimestamp("first_seen")),
                new DateTime(rs.getTimestamp("last_seen")),
                rs.getInt("ssid_count"),
                rs.getInt("requested_ssid_count"),
                rs.getInt("client_count"),
                rs.getInt("peak"),
                rs.getInt("threshold"),
                rs.getLong("beacon_frames"),
                rs.getLong("proberesp_frames"),
                rs.getLong("dropped_ssid_frames"),
                Arrays.asList((String[]) rs.getArray("sample_ssids").getArray())
        );
    }

}
