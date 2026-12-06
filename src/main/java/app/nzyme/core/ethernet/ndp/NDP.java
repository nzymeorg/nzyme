package app.nzyme.core.ethernet.ndp;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.StatementTimeLimit;
import app.nzyme.core.database.generic.AggregationPage;
import app.nzyme.core.database.generic.ThreeColumnHistogramOrderColumn;
import app.nzyme.core.database.generic.ThreeColumnWithKeyHistogramOrderColumn;
import app.nzyme.core.ethernet.Ethernet;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.Filters;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.mapper.RowMapper;
import org.jdbi.v3.core.statement.Query;
import org.jdbi.v3.core.statement.StatementContext;
import org.joda.time.DateTime;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public class NDP {

    public static final String ROUTER_SOLICITATION = "ROUTER_SOLICITATION";
    public static final String NEIGHBOR_SOLICITATION = "NEIGHBOR_SOLICITATION";
    public static final String NEIGHBOR_ADVERTISEMENT = "NEIGHBOR_ADVERTISEMENT";

    public static final List<String> MESSAGE_TYPES = List.of(
            ROUTER_SOLICITATION, NEIGHBOR_SOLICITATION, NEIGHBOR_ADVERTISEMENT
    );

    // A router is at the MAC address its advertisement names, which is not always the one the frame came from.
    public static final String ROUTER_MAC = "COALESCE(source_link_layer_address, source_mac)";

    // The same for neighbors: an advertisement names it as target, a solicitation as source link-layer address.
    public static final String NEIGHBOR_MAC =
            "COALESCE(target_link_layer_address, source_link_layer_address, source_mac)";

    private static final String OTHER_SENDER =
            "CASE WHEN source_mac IS DISTINCT FROM " + ROUTER_MAC + " THEN source_mac END";

    private static final String ANNOUNCED_NETWORK = "(elem ->> 'prefix') || '/' || (elem ->> 'prefix_length')";

    private static final int HISTOGRAM_TIMEOUT_MS = 30000;

    public enum Announcement {

        PREFIXES("prefixes", "jsonb_array_elements", ANNOUNCED_NETWORK, true),
        ROUTES("routes", "jsonb_array_elements", ANNOUNCED_NETWORK, true),
        DNS_SERVERS("dns_servers", "jsonb_array_elements_text", "elem", false);

        private final String column;
        private final String elements;
        private final String value;
        private final boolean network;

        Announcement(String column, String elements, String value, boolean network) {
            this.column = column;
            this.elements = elements;
            this.value = value;
            this.network = network;
        }

        public String column() {
            return column;
        }

        // A network also matches without its length.
        public String containsSql(String bindId) {
            return "EXISTS (SELECT 1 FROM " + elements + "(" + column + ") AS elem WHERE lower(:" + bindId + ") IN (" +
                    value + (network ? ", elem ->> 'prefix'" : "") + "))";
        }

    }

    public enum MessageOrderColumn {

        LAST_SEEN("last_seen"),
        MESSAGE_TYPE("message_type"),
        SOURCE_MAC("source_mac"),
        SOURCE_ADDRESS("source_address"),
        DESTINATION_ADDRESS("destination_address"),
        TARGET_ADDRESS("target_address"),
        HOP_LIMIT("hop_limit"),
        PACKET_COUNT("packet_count");

        private final String columnName;

        MessageOrderColumn(String columnName) {
            this.columnName = columnName;
        }

        public String getColumnName() {
            return columnName;
        }

    }

    public enum RouterAdvertisementOrderColumn {

        LAST_SEEN("last_seen"),
        SOURCE_MAC(ROUTER_MAC),
        SOURCE_ADDRESS("source_address"),
        PREFERENCE("preference"),
        ROUTER_LIFETIME("router_lifetime"),
        HOP_LIMIT("hop_limit"),
        PACKET_COUNT("packet_count");

        private final String columnName;

        RouterAdvertisementOrderColumn(String columnName) {
            this.columnName = columnName;
        }

        public String getColumnName() {
            return columnName;
        }

    }

    public record Message(UUID tapUuid, String messageType, @Nullable String sourceMac,
                          @Nullable String destinationMac, String sourceAddress, String destinationAddress,
                          int hopLimit, @Nullable String targetAddress, @Nullable String sourceLinkLayerAddress,
                          @Nullable String targetLinkLayerAddress, @Nullable Boolean router,
                          @Nullable Boolean solicited, @Nullable Boolean overrides, long packetCount,
                          DateTime firstSeen, DateTime lastSeen) { }

    public record RouterAdvertisement(UUID tapUuid, @Nullable String sourceMac, @Nullable String destinationMac,
                                      String sourceAddress, String destinationAddress, int hopLimit,
                                      @Nullable String sourceLinkLayerAddress, int currentHopLimit, boolean managed,
                                      boolean otherConfiguration, String preference, int routerLifetime,
                                      long reachableTime, long retransmitTimer, @Nullable Long mtu, String prefixes,
                                      String routes, String dnsServers, @Nullable Long dnsServersLifetime,
                                      String dnsSearchList, long packetCount, DateTime firstSeen,
                                      DateTime lastSeen) { }

    public record StatisticsBucket(DateTime bucket, long neighborSolicitations, long neighborAdvertisements,
                                   long routerSolicitations) { }

    public record SourceTargets(String mac, long targets, long packets) { }

    public record AddressPair(String mac, String address, long packets) { }

    public record Router(String mac, String address, @Nullable String otherSender, long packets) { }

    public record AnnouncedValue(String value, long routers, long packets) { }

    private record HistogramRow<T>(long total, @Nullable T value) { }

    private final NzymeNode nzyme;

    public NDP(Ethernet ethernet) {
        this.nzyme = ethernet.getNzyme();
    }

    public long countAllMessages(TimeRange timeRange, Filters filters, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new NdpFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM ndp_messages " +
                                "WHERE last_seen >= :tr_from AND last_seen <= :tr_to " +
                                "AND tap_uuid IN (<taps>) " + filterFragment.whereSql())
                        .bindList("taps", taps)
                        .bindMap(filterFragment.bindings())
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .mapTo(Long.class)
                        .one()
        );
    }

    public List<Message> findAllMessages(TimeRange timeRange,
                                         Filters filters,
                                         int limit,
                                         int offset,
                                         MessageOrderColumn orderColumn,
                                         OrderDirection orderDirection,
                                         List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new NdpFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT tap_uuid, message_type, source_mac, destination_mac, " +
                                "host(source_address) AS source_address, " +
                                "host(destination_address) AS destination_address, hop_limit, " +
                                "host(target_address) AS target_address, source_link_layer_address, " +
                                "target_link_layer_address, router, solicited, overrides, packet_count, " +
                                "first_seen, last_seen FROM ndp_messages " +
                                "WHERE last_seen >= :tr_from AND last_seen <= :tr_to " +
                                "AND tap_uuid IN (<taps>) " + filterFragment.whereSql() + " " +
                                "ORDER BY <order_column> <order_direction>, id DESC " +
                                "LIMIT :limit OFFSET :offset")
                        .bindList("taps", taps)
                        .bindMap(filterFragment.bindings())
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .define("order_column", orderColumn.getColumnName())
                        .define("order_direction", orderDirection)
                        .map((rs, ctx) -> new Message(
                                UUID.fromString(rs.getString("tap_uuid")),
                                rs.getString("message_type"),
                                rs.getString("source_mac"),
                                rs.getString("destination_mac"),
                                rs.getString("source_address"),
                                rs.getString("destination_address"),
                                rs.getInt("hop_limit"),
                                rs.getString("target_address"),
                                rs.getString("source_link_layer_address"),
                                rs.getString("target_link_layer_address"),
                                nullableBoolean(rs, "router"),
                                nullableBoolean(rs, "solicited"),
                                nullableBoolean(rs, "overrides"),
                                rs.getLong("packet_count"),
                                new DateTime(rs.getTimestamp("first_seen")),
                                new DateTime(rs.getTimestamp("last_seen"))
                        ))
                        .list()
        );
    }

    public List<StatisticsBucket> getStatistics(TimeRange timeRange,
                                                Bucketing.BucketingConfiguration bucketing,
                                                Filters filters,
                                                List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new NdpFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT date_trunc(:date_trunc, last_seen) AS bucket, " +
                                "COALESCE(SUM(packet_count) FILTER (WHERE message_type = '" + NEIGHBOR_SOLICITATION + "'), 0) " +
                                "AS neighbor_solicitations, " +
                                "COALESCE(SUM(packet_count) FILTER (WHERE message_type = '" + NEIGHBOR_ADVERTISEMENT + "'), 0) " +
                                "AS neighbor_advertisements, " +
                                "COALESCE(SUM(packet_count) FILTER (WHERE message_type = '" + ROUTER_SOLICITATION + "'), 0) " +
                                "AS router_solicitations " +
                                "FROM ndp_messages WHERE last_seen >= :tr_from AND last_seen <= :tr_to " +
                                "AND tap_uuid IN (<taps>) " + filterFragment.whereSql() + " " +
                                "GROUP BY bucket ORDER BY bucket DESC")
                        .bind("date_trunc", bucketing.type().getDateTruncName())
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .bindMap(filterFragment.bindings())
                        .bindList("taps", taps)
                        .map((rs, ctx) -> new StatisticsBucket(
                                new DateTime(rs.getTimestamp("bucket")),
                                rs.getLong("neighbor_solicitations"),
                                rs.getLong("neighbor_advertisements"),
                                rs.getLong("router_solicitations")
                        ))
                        .list()
        );
    }

    public AggregationPage<SourceTargets> getMessageSources(String messageType,
                                                               TimeRange timeRange,
                                                               Filters filters,
                                                               int limit,
                                                               int offset,
                                                               ThreeColumnWithKeyHistogramOrderColumn orderColumn,
                                                               OrderDirection orderDirection,
                                                               List<UUID> taps) {
        String order = switch (orderColumn) {
            case KEY -> "mac";
            case VALUE1 -> "targets";
            case VALUE2 -> "packets";
        };

        // Grouped twice, because COUNT(DISTINCT) would sort every message of the time range.
        return histogram("SELECT mac, COUNT(*) AS targets, SUM(packets) AS packets FROM (" +
                        "SELECT " + NEIGHBOR_MAC + " AS mac, SUM(packet_count) AS packets FROM ndp_messages " +
                        "WHERE last_seen >= :tr_from AND last_seen <= :tr_to AND tap_uuid IN (<taps>) " +
                        "AND message_type = :message_type AND " + NEIGHBOR_MAC + " IS NOT NULL " +
                        "AND target_address IS NOT NULL <filters> GROUP BY " + NEIGHBOR_MAC + ", target_address" +
                        ") AS pairs GROUP BY mac",
                FilterSql.generate(filters, new NdpFilters()), messageType, order + " <order_direction>, mac",
                orderDirection, timeRange, taps, limit, offset,
                (rs, ctx) -> new SourceTargets(rs.getString("mac"), rs.getLong("targets"), rs.getLong("packets")));
    }

    public AggregationPage<AddressPair> getMessagePairs(String messageType,
                                                           TimeRange timeRange,
                                                           Filters filters,
                                                           int limit,
                                                           int offset,
                                                           ThreeColumnHistogramOrderColumn orderColumn,
                                                           OrderDirection orderDirection,
                                                           List<UUID> taps) {
        return histogram("SELECT " + NEIGHBOR_MAC + " AS mac, target_address AS address, " +
                        "host(target_address) AS address_text, SUM(packet_count) AS packets FROM ndp_messages " +
                        "WHERE last_seen >= :tr_from AND last_seen <= :tr_to AND tap_uuid IN (<taps>) " +
                        "AND message_type = :message_type AND " + NEIGHBOR_MAC + " IS NOT NULL " +
                        "AND target_address IS NOT NULL <filters> GROUP BY " + NEIGHBOR_MAC + ", target_address",
                FilterSql.generate(filters, new NdpFilters()), messageType, pairOrder(orderColumn), orderDirection,
                timeRange, taps, limit, offset, NDP::addressPair);
    }

    public AggregationPage<Router> getRouters(TimeRange timeRange,
                                                      Filters filters,
                                                      int limit,
                                                      int offset,
                                                      ThreeColumnHistogramOrderColumn orderColumn,
                                                      OrderDirection orderDirection,
                                                      List<UUID> taps) {
        return histogram("SELECT " + ROUTER_MAC + " AS mac, source_address AS address, " +
                        "host(source_address) AS address_text, " + OTHER_SENDER + " AS other_sender, " +
                        "SUM(packet_count) AS packets FROM ndp_router_advertisements " +
                        "WHERE last_seen >= :tr_from AND last_seen <= :tr_to AND tap_uuid IN (<taps>) " +
                        "AND " + ROUTER_MAC + " IS NOT NULL <filters> " +
                        "GROUP BY " + ROUTER_MAC + ", source_address, " + OTHER_SENDER,
                FilterSql.generate(filters, new NdpRouterAdvertisementFilters()), null,
                pairOrder(orderColumn) + ", other_sender NULLS FIRST", orderDirection, timeRange, taps, limit, offset,
                (rs, ctx) -> new Router(rs.getString("mac"), rs.getString("address_text"),
                        rs.getString("other_sender"), rs.getLong("packets")));
    }

    public AggregationPage<AnnouncedValue> getAnnouncedValues(Announcement announcement,
                                                                 TimeRange timeRange,
                                                                 Filters filters,
                                                                 int limit,
                                                                 int offset,
                                                                 ThreeColumnWithKeyHistogramOrderColumn orderColumn,
                                                                 OrderDirection orderDirection,
                                                                 List<UUID> taps) {
        String order = switch (orderColumn) {
            case KEY -> "value";
            case VALUE1 -> "routers";
            case VALUE2 -> "packets";
        };

        return histogram("SELECT value, COUNT(router) AS routers, SUM(packets) AS packets FROM (" +
                        "SELECT announced.value AS value, ra.router AS router, SUM(ra.packet_count) AS packets " +
                        "FROM (SELECT " + announcement.column + " AS list, " + ROUTER_MAC + " AS router, " +
                        OTHER_SENDER + " AS other_sender, packet_count FROM ndp_router_advertisements " +
                        "WHERE last_seen >= :tr_from AND last_seen <= :tr_to AND tap_uuid IN (<taps>) " +
                        "<filters>) AS ra " +
                        "CROSS JOIN LATERAL (SELECT DISTINCT " + announcement.value + " AS value " +
                        "FROM " + announcement.elements + "(ra.list) AS elem) AS announced " +
                        "WHERE announced.value IS NOT NULL " +
                        "GROUP BY announced.value, ra.router, ra.other_sender" +
                        ") AS per_router GROUP BY value",
                FilterSql.generate(filters, new NdpRouterAdvertisementFilters()), null,
                order + " <order_direction>, value", orderDirection, timeRange, taps, limit, offset,
                (rs, ctx) -> new AnnouncedValue(rs.getString("value"), rs.getLong("routers"), rs.getLong("packets")));
    }

    private static String pairOrder(ThreeColumnHistogramOrderColumn orderColumn) {
        return switch (orderColumn) {
            case VALUE1 -> "mac <order_direction>, address";
            case VALUE2 -> "address <order_direction>, mac";
            case VALUE3 -> "packets <order_direction>, mac, address";
        };
    }

    private static AddressPair addressPair(ResultSet rs, StatementContext ctx) throws SQLException {
        return new AddressPair(rs.getString("mac"), rs.getString("address_text"), rs.getLong("packets"));
    }

    // The first column of a group is never NULL. The join returns the number of groups also for a page behind the
    // last group, as one row without a group.
    private <T> AggregationPage<T> histogram(String groupsSql,
                                                FilterSqlFragment filterFragment,
                                                @Nullable String messageType,
                                                String order,
                                                OrderDirection orderDirection,
                                                TimeRange timeRange,
                                                List<UUID> taps,
                                                int limit,
                                                int offset,
                                                RowMapper<T> mapper) {
        if (taps.isEmpty()) {
            return AggregationPage.empty();
        }

        List<HistogramRow<T>> rows = StatementTimeLimit.run(nzyme.getDatabase(), HISTOGRAM_TIMEOUT_MS, handle -> {
            Query query = handle.createQuery("WITH groups AS (" + groupsSql + ") " +
                            "SELECT total.total_groups, page.* " +
                            "FROM (SELECT COUNT(*) AS total_groups FROM groups) AS total " +
                            "LEFT JOIN (SELECT * FROM groups ORDER BY " + order + " " +
                            "LIMIT :limit OFFSET :offset) AS page ON TRUE ORDER BY " + order)
                    .define("filters", filterFragment.whereSql())
                    .define("order_direction", orderDirection)
                    .bindList("taps", taps)
                    .bindMap(filterFragment.bindings())
                    .bind("tr_from", timeRange.from())
                    .bind("tr_to", timeRange.to())
                    .bind("limit", limit)
                    .bind("offset", offset);

            if (messageType != null) {
                query.bind("message_type", messageType);
            }

            return query.map((rs, ctx) -> new HistogramRow<>(
                    rs.getLong("total_groups"), rs.getObject(2) == null ? null : mapper.map(rs, ctx)
            )).list();
        });

        return new AggregationPage<>(
                rows.stream().map(HistogramRow::value).filter(Objects::nonNull).toList(), rows.get(0).total()
        );
    }

    public long countAllRouterAdvertisements(TimeRange timeRange, Filters filters, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new NdpRouterAdvertisementFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM ndp_router_advertisements " +
                                "WHERE last_seen >= :tr_from AND last_seen <= :tr_to " +
                                "AND tap_uuid IN (<taps>) " + filterFragment.whereSql())
                        .bindList("taps", taps)
                        .bindMap(filterFragment.bindings())
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .mapTo(Long.class)
                        .one()
        );
    }

    public List<RouterAdvertisement> findAllRouterAdvertisements(TimeRange timeRange,
                                                                 Filters filters,
                                                                 int limit,
                                                                 int offset,
                                                                 RouterAdvertisementOrderColumn orderColumn,
                                                                 OrderDirection orderDirection,
                                                                 List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new NdpRouterAdvertisementFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT tap_uuid, source_mac, destination_mac, " +
                                "host(source_address) AS source_address, " +
                                "host(destination_address) AS destination_address, hop_limit, " +
                                "source_link_layer_address, current_hop_limit, managed, other_configuration, " +
                                "preference, router_lifetime, reachable_time, retransmit_timer, mtu, " +
                                "prefixes::text AS prefixes, routes::text AS routes, " +
                                "dns_servers::text AS dns_servers, dns_servers_lifetime, " +
                                "dns_search_list::text AS dns_search_list, packet_count, first_seen, last_seen " +
                                "FROM ndp_router_advertisements " +
                                "WHERE last_seen >= :tr_from AND last_seen <= :tr_to " +
                                "AND tap_uuid IN (<taps>) " + filterFragment.whereSql() + " " +
                                "ORDER BY <order_column> <order_direction>, id DESC " +
                                "LIMIT :limit OFFSET :offset")
                        .bindList("taps", taps)
                        .bindMap(filterFragment.bindings())
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .define("order_column", orderColumn.getColumnName())
                        .define("order_direction", orderDirection)
                        .map((rs, ctx) -> new RouterAdvertisement(
                                UUID.fromString(rs.getString("tap_uuid")),
                                rs.getString("source_mac"),
                                rs.getString("destination_mac"),
                                rs.getString("source_address"),
                                rs.getString("destination_address"),
                                rs.getInt("hop_limit"),
                                rs.getString("source_link_layer_address"),
                                rs.getInt("current_hop_limit"),
                                rs.getBoolean("managed"),
                                rs.getBoolean("other_configuration"),
                                rs.getString("preference"),
                                rs.getInt("router_lifetime"),
                                rs.getLong("reachable_time"),
                                rs.getLong("retransmit_timer"),
                                nullableLong(rs, "mtu"),
                                rs.getString("prefixes"),
                                rs.getString("routes"),
                                rs.getString("dns_servers"),
                                nullableLong(rs, "dns_servers_lifetime"),
                                rs.getString("dns_search_list"),
                                rs.getLong("packet_count"),
                                new DateTime(rs.getTimestamp("first_seen")),
                                new DateTime(rs.getTimestamp("last_seen"))
                        ))
                        .list()
        );
    }

    private static Boolean nullableBoolean(ResultSet rs, String column) throws SQLException {
        boolean value = rs.getBoolean(column);
        return rs.wasNull() ? null : value;
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

}
