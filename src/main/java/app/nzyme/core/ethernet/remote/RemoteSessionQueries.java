package app.nzyme.core.ethernet.remote;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.StatementTimeLimit;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.generic.L4AddressDataAddressNumberNumberAggregationResult;
import app.nzyme.core.database.generic.StringNumberNumberAggregationResult;
import app.nzyme.core.database.generic.ThreeColumnWithKeyHistogramOrderColumn;
import app.nzyme.core.ethernet.L4Type;
import app.nzyme.core.shared.db.GenericIntegerHistogramEntry;
import app.nzyme.core.util.BucketSeries;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.core.util.filters.SqlFilterProvider;
import com.google.common.collect.Maps;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.mapper.RowMapper;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/*
 * Queries of the sessions of one protocol in a table, alias "s", that names the TCP session or UDP conversation of
 * each, alias "tcp", by key. Everything a source is made of is code of the caller, never input of a user.
 */
public class RemoteSessionQueries {

    public enum Side {

        CLIENT("client", "source"),
        SERVER("server", "destination");

        private final String alias;
        private final String tcpPrefix;

        Side(String alias, String tcpPrefix) {
            this.alias = alias;
            this.tcpPrefix = tcpPrefix;
        }

    }

    /*
     * Where the sessions are: the table, the column with the session key, the transport, a condition that every row of
     * the protocol meets (or null, where the table only has one protocol), the values of the protocol as
     * aggregate expressions by the name they are selected as, and the number of bytes of a session that one or more taps recorded.
     */
    public record Source(String table,
                         String keyColumn,
                         L4Type l4Type,
                         @Nullable String condition,
                         Map<String, String> columns,
                         String bytes) {

        public Source(String table,
                      String keyColumn,
                      L4Type l4Type,
                      @Nullable String condition,
                      Map<String, String> columns) {
            this(table, keyColumn, l4Type, condition, columns, "MAX(s.bytes_count)");
        }

        public static Map<String, String> columns(List<String> columns) {
            Map<String, String> aggregates = Maps.newLinkedHashMap();
            for (String column : columns) {
                aggregates.put(column, "MIN(s." + column + ")");
            }

            return aggregates;
        }

    }

    // The tap stops reporting a session when it stops tracking it, so the status it reported last can be stale.
    public static final String STATUS = "CASE WHEN tcp.state IN ('SYNSENT', 'SYNRECEIVED', 'ESTABLISHED', " +
            "'FINWAIT1', 'FINWAIT2', 'ACTIVE') THEN 'Active' WHEN tcp.state IN ('CLOSEDTIMEOUT', 'CLOSEDTIMEOUTNODE') " +
            "THEN 'InactiveTimeout' WHEN tcp.state IS NOT NULL THEN 'Inactive' ELSE s.connection_status END";

    private static final int TIME_LIMIT_MS = 30_000;

    /*
     * Taps that recorded the same session did not all see as much of it. What one of them read stands over what
     * another did not observe, and a list one of them read over the empty list of another.
     */
    public static String decided(String expression) {
        return "COALESCE(MIN(NULLIF(" + expression + ", '" + RemoteAccessField.NOT_OBSERVED + "')), " +
                "MIN(" + expression + "))";
    }

    public static String listed(String expression) {
        return "COALESCE(MIN(NULLIF(" + expression + ", '{}')), MIN(" + expression + "))";
    }

    private static final String TIME_RANGE_WITHIN =
            "s.most_recent_segment_time >= :tr_from AND s.most_recent_segment_time <= :tr_to ";

    private static final String TIME_RANGE_OVERLAPS =
            "s.most_recent_segment_time >= :tr_from AND s.established_at <= :tr_to ";

    private final NzymeNode nzyme;
    private final Supplier<SqlFilterProvider> filterProvider;

    private final String key;
    private final String keyColumn;
    private final String condition;
    private final String from;
    private final String sessionColumns;

    public RemoteSessionQueries(NzymeNode nzyme, Source source, Supplier<SqlFilterProvider> filterProvider) {
        this.nzyme = nzyme;
        this.filterProvider = filterProvider;

        this.keyColumn = source.keyColumn();
        this.key = "s." + source.keyColumn();
        this.condition = source.condition() == null ? "" : "AND " + source.condition() + " ";

        this.from = "FROM " + source.table() + " AS s " +
                "LEFT JOIN l4_sessions AS tcp ON tcp.tap_uuid = s.tap_uuid " +
                "AND tcp.l4_type = '" + source.l4Type().name() + "' AND tcp.session_key = " + key + " ";

        // A session that several taps recorded under the same key is one session.
        this.sessionColumns = "SELECT " + key + " AS " + keyColumn + ", " +
                source.columns().entrySet().stream()
                        .map(column -> column.getValue() + " AS " + column.getKey() + ", ")
                        .collect(Collectors.joining()) +
                addressColumns(Side.CLIENT) +
                addressColumns(Side.SERVER) +
                "MIN(" + STATUS + ") AS connection_status, " +
                source.bytes() + " AS bytes_count, " +
                "MIN(s.established_at) AS established_at, " +
                "MAX(s.terminated_at) AS terminated_at, " +
                "MAX(s.most_recent_segment_time) AS most_recent_segment_time, " +
                "(EXTRACT(EPOCH FROM (MAX(s.most_recent_segment_time) - MIN(s.established_at))) * 1000)::bigint " +
                "AS duration_ms ";
    }

    public long count(TimeRange timeRange, Filters filters, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, filterProvider.get());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery("SELECT COUNT(*) FROM (" +
                                "SELECT " + key + " " + from +
                                "WHERE " + TIME_RANGE_WITHIN + condition +
                                "AND s.tap_uuid IN (<taps>) " + filterFragment.whereSql() + " " +
                                "GROUP BY " + key + " HAVING 1=1 " + filterFragment.havingSql() + " " +
                                ") AS sessions")
                        .bindList("taps", taps)
                        .bindMap(filterFragment.bindings())
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .mapTo(Long.class)
                        .one()
        );
    }

    public <T> List<T> find(Class<T> entry,
                            TimeRange timeRange,
                            Filters filters,
                            String orderExpression,
                            OrderDirection orderDirection,
                            int limit,
                            int offset,
                            List<UUID> taps) {
        return find(mapper(entry), timeRange, filters, orderExpression, orderDirection, limit, offset, taps);
    }

    public <T> List<T> find(RowMapper<T> mapper,
                            TimeRange timeRange,
                            Filters filters,
                            String orderExpression,
                            OrderDirection orderDirection,
                            int limit,
                            int offset,
                            List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, filterProvider.get());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery(sessions(filterFragment, TIME_RANGE_WITHIN) +
                                "ORDER BY <order_expression> <order_direction>, " + key + " ASC " +
                                "LIMIT :limit OFFSET :offset")
                        .bindList("taps", taps)
                        .bindMap(filterFragment.bindings())
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .define("order_expression", orderExpression)
                        .define("order_direction", orderDirection)
                        .map(mapper)
                        .list()
        );
    }

    public <T> Optional<T> findOne(Class<T> entry, String sessionKey, List<UUID> taps) {
        return findOne(mapper(entry), sessionKey, taps);
    }

    public <T> Optional<T> findOne(RowMapper<T> mapper, String sessionKey, List<UUID> taps) {
        if (taps.isEmpty()) {
            return Optional.empty();
        }

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery(sessionColumns + from +
                                "WHERE " + key + " = :session_key " + condition + "AND s.tap_uuid IN (<taps>) " +
                                "GROUP BY " + key)
                        .bindList("taps", taps)
                        .bind("session_key", sessionKey)
                        .map(mapper)
                        .findOne()
        );
    }

    public List<GenericIntegerHistogramEntry> activeSessionsHistogram(TimeRange timeRange,
                                                                      Bucketing.BucketingConfiguration bucketing,
                                                                      Filters filters,
                                                                      List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, filterProvider.get());

        /*
         * A session is in every bucket from the one it started in to the one it was seen last in. Counting the
         * sessions that started up to a bucket and taking off those that ended before it reads every session once.
         */
        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                BucketSeries.bind(handle.createQuery("WITH sess AS (" +
                                "SELECT x.established_at, x.most_recent_segment_time " +
                                "FROM (" + sessions(filterFragment, TIME_RANGE_OVERLAPS) + ") AS x), " +
                                BucketSeries.of("(SELECT MIN(established_at) FROM sess)",
                                        "(SELECT MAX(most_recent_segment_time) FROM sess)") +
                                ", spans AS (" +
                                "SELECT GREATEST(" + BucketSeries.numberOf("sess.established_at") + ", 0) AS first, " +
                                BucketSeries.numberOf("sess.most_recent_segment_time") + " AS last " +
                                "FROM sess CROSS JOIN series), " +
                                "starts AS (SELECT first AS i, COUNT(*) AS n FROM spans WHERE last >= 0 GROUP BY first), " +
                                "ends AS (SELECT last AS i, COUNT(*) AS n FROM spans WHERE last >= 0 GROUP BY last) " +
                                "SELECT b.bucket AS bucket, (SUM(COALESCE(st.n, 0)) OVER (ORDER BY b.i) - " +
                                "COALESCE(SUM(COALESCE(en.n, 0)) OVER (ORDER BY b.i " +
                                "ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING), 0))::int AS value " +
                                "FROM buckets AS b " +
                                "LEFT JOIN starts AS st ON st.i = b.i " +
                                "LEFT JOIN ends AS en ON en.i = b.i " +
                                "ORDER BY b.bucket DESC"), timeRange, bucketing)
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .bindList("taps", taps)
                        .bindMap(filterFragment.bindings())
                        .mapTo(GenericIntegerHistogramEntry.class)
                        .list()
        );
    }

    public long countAddresses(Side side, TimeRange timeRange, Filters filters, List<UUID> taps) {
        return countDistinct("sess." + side.alias + "_address", timeRange, filters, taps);
    }

    public List<L4AddressDataAddressNumberNumberAggregationResult> topAddresses(Side side,
                                                                                TimeRange timeRange,
                                                                                Filters filters,
                                                                                int limit,
                                                                                int offset,
                                                                                ThreeColumnWithKeyHistogramOrderColumn orderColumn,
                                                                                OrderDirection orderDirection,
                                                                                List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, filterProvider.get());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery("WITH sess AS (" + sessions(filterFragment, TIME_RANGE_WITHIN) + ") " +
                                "SELECT " + keyAddressColumns(side) +
                                "COUNT(*) AS value1, COALESCE(SUM(sess.bytes_count), 0)::bigint AS value2 " +
                                "FROM sess " +
                                "WHERE sess." + side.alias + "_address IS NOT NULL " +
                                "GROUP BY sess." + side.alias + "_address " +
                                "ORDER BY <order_column> <order_direction>, key ASC " +
                                "LIMIT :limit OFFSET :offset")
                        .bindList("taps", taps)
                        .bindMap(filterFragment.bindings())
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .define("order_column", orderColumn.getColumnName())
                        .define("order_direction", orderDirection)
                        .mapTo(L4AddressDataAddressNumberNumberAggregationResult.class)
                        .list()
        );
    }

    public long countValues(String column, TimeRange timeRange, Filters filters, List<UUID> taps) {
        return countDistinct(valueExpression(column), timeRange, filters, taps);
    }

    public List<StringNumberNumberAggregationResult> topValues(String column,
                                                               TimeRange timeRange,
                                                               Filters filters,
                                                               int limit,
                                                               int offset,
                                                               ThreeColumnWithKeyHistogramOrderColumn orderColumn,
                                                               OrderDirection orderDirection,
                                                               List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, filterProvider.get());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery("WITH sess AS (" + sessions(filterFragment, TIME_RANGE_WITHIN) + ") " +
                                "SELECT v.value AS key, COUNT(*) AS value1, " +
                                "COALESCE(SUM(v.bytes_count), 0)::bigint AS value2 " +
                                "FROM (SELECT " + valueExpression(column) + " AS value, sess.bytes_count " +
                                "FROM sess) AS v " +
                                "WHERE v.value IS NOT NULL " +
                                "GROUP BY v.value " +
                                "ORDER BY <order_column> <order_direction>, key ASC " +
                                "LIMIT :limit OFFSET :offset")
                        .bindList("taps", taps)
                        .bindMap(filterFragment.bindings())
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .define("order_column", orderColumn.getColumnName())
                        .define("order_direction", orderDirection)
                        .mapTo(StringNumberNumberAggregationResult.class)
                        .list()
        );
    }

    private long countDistinct(String expression, TimeRange timeRange, Filters filters, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, filterProvider.get());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery("SELECT COUNT(DISTINCT " + expression + ") FROM (" +
                                sessions(filterFragment, TIME_RANGE_WITHIN) + ") AS sess")
                        .bindList("taps", taps)
                        .bindMap(filterFragment.bindings())
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .mapTo(Long.class)
                        .one()
        );
    }

    private String sessions(FilterSqlFragment filterFragment, String timeRangeCondition) {
        return sessionColumns + from +
                "WHERE " + timeRangeCondition + condition +
                "AND s.tap_uuid IN (<taps>) " + filterFragment.whereSql() + " " +
                "GROUP BY " + key + " HAVING 1=1 " + filterFragment.havingSql() + " ";
    }

    private <T> RowMapper<T> mapper(Class<T> entry) {
        return (rs, ctx) -> ctx.findRowMapperFor(entry)
                .orElseThrow(() -> new IllegalStateException("No row mapper for [" + entry + "]."))
                .map(rs, ctx);
    }

    private static String valueExpression(String column) {
        return "NULLIF(sess." + column + "::text, '')";
    }

    private static String addressColumns(Side side) {
        String tcp = "tcp." + side.tcpPrefix;
        String a = side.alias;

        return "MIN(" + tcp + "_address) AS " + a + "_address, " +
                "MIN(" + tcp + "_mac) AS " + a + "_mac, " +
                "MIN(" + tcp + "_port) AS " + a + "_port, " +
                "MIN(" + tcp + "_address_geo_asn_number) AS " + a + "_address_geo_asn_number, " +
                "MIN(" + tcp + "_address_geo_asn_name) AS " + a + "_address_geo_asn_name, " +
                "MIN(" + tcp + "_address_geo_asn_domain) AS " + a + "_address_geo_asn_domain, " +
                "MIN(" + tcp + "_address_geo_city) AS " + a + "_address_geo_city, " +
                "MIN(" + tcp + "_address_geo_country_code) AS " + a + "_address_geo_country_code, " +
                "MIN(" + tcp + "_address_geo_latitude) AS " + a + "_address_geo_latitude, " +
                "MIN(" + tcp + "_address_geo_longitude) AS " + a + "_address_geo_longitude, " +
                "BOOL_OR(" + tcp + "_address_is_site_local) AS " + a + "_address_is_site_local, " +
                "BOOL_OR(" + tcp + "_address_is_loopback) AS " + a + "_address_is_loopback, " +
                "BOOL_OR(" + tcp + "_address_is_multicast) AS " + a + "_address_is_multicast, ";
    }

    private static String keyAddressColumns(Side side) {
        String s = "sess." + side.alias;

        return "host(" + s + "_address) AS key, " +
                "host(" + s + "_address) AS key_address, " +
                "MAX(" + s + "_mac) AS key_mac, " +
                "MAX(" + s + "_port) AS key_port, " +
                "MAX(" + s + "_address_geo_asn_number) AS key_address_geo_asn_number, " +
                "MAX(" + s + "_address_geo_asn_name) AS key_address_geo_asn_name, " +
                "MAX(" + s + "_address_geo_asn_domain) AS key_address_geo_asn_domain, " +
                "MAX(" + s + "_address_geo_city) AS key_address_geo_city, " +
                "MAX(" + s + "_address_geo_country_code) AS key_address_geo_country_code, " +
                "MAX(" + s + "_address_geo_latitude) AS key_address_geo_latitude, " +
                "MAX(" + s + "_address_geo_longitude) AS key_address_geo_longitude, " +
                "BOOL_OR(" + s + "_address_is_site_local) AS key_address_is_site_local, " +
                "BOOL_OR(" + s + "_address_is_loopback) AS key_address_is_loopback, " +
                "BOOL_OR(" + s + "_address_is_multicast) AS key_address_is_multicast, ";
    }

}
