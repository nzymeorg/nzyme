package app.nzyme.core.ethernet.snmp;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.StatementTimeLimit;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.generic.StringNumberNumberAggregationResult;
import app.nzyme.core.database.generic.ThreeColumnWithKeyHistogramOrderColumn;
import app.nzyme.core.ethernet.Ethernet;
import app.nzyme.core.shared.db.GenericIntegerHistogramEntry;
import app.nzyme.core.util.BucketSeries;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.Filters;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.mapper.RowMapper;
import org.joda.time.DateTime;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/*
 * SNMP is not a session: a manager asks an agent again and again. What is stored is a pair, a manager and an agent
 * with the version and the community or user name they use, counted per tap and minute in snmp_pairs.
 */
public class SNMP {

    public enum OrderColumn {

        MANAGER_ADDRESS("manager_address::inet"),
        MANAGER_MAC("manager_mac"),
        AGENT_ADDRESS("agent_address::inet"),
        AGENT_MAC("agent_mac"),
        TYPE("type"),
        VERSION("version"),
        COMMUNITY("community"),
        USER_NAME("user_name"),
        // A pair has one or the other.
        COMMUNITY_OR_USER_NAME("COALESCE(community, user_name)"),
        SECURITY_LEVEL("security_level"),
        SYSTEM_NAME("system_name"),
        READ_REQUESTS("read_requests"),
        WRITE_REQUESTS("write_requests"),
        RESPONSES("responses"),
        ERROR_RESPONSES("error_responses"),
        NOTIFICATIONS("notifications"),
        MESSAGES("messages"),
        BYTES_COUNT("bytes_count"),
        FIRST_SEEN("first_seen"),
        LAST_SEEN("last_seen");

        private final String column;

        OrderColumn(String column) {
            this.column = column;
        }

        public String getColumn() {
            return column;
        }

    }

    public enum Value {

        VERSION("version"),
        COMMUNITY("community"),
        USER_NAME("user_name"),
        SECURITY_LEVEL("security_level");

        private final String column;

        Value(String column) {
            this.column = column;
        }

        public String getColumn() {
            return column;
        }

    }

    public enum Side {

        MANAGER("manager", "agent"),
        AGENT("agent", "manager");

        private final String column;
        private final String other;

        Side(String column, String other) {
            this.column = column;
            this.other = other;
        }

    }

    public record Pair(String pairKey, String managerAddress, @Nullable String managerMac, String agentAddress,
                       @Nullable String agentMac, String type, String version, @Nullable String communityType,
                       @Nullable String community, @Nullable String userName, @Nullable String securityLevel,
                       @Nullable String engineId, @Nullable String systemName, @Nullable String systemDescription,
                       long readRequests, long writeRequests, long responses, long errorResponses,
                       long notifications, long messages, long bytesCount, DateTime firstSeen, DateTime lastSeen) {}

    public record AddressCount(String address, @Nullable String mac, long value1, long value2) {}

    // A community that somebody chose is not stored. All of them are shown, sorted and filtered as "Custom".
    static final String COMMUNITY = "COALESCE(s.community, CASE WHEN s.community_type = 'Custom' THEN 'Custom' END)";

    /*
     * Communities that devices ship with or that documentation uses, the same list the taps have. Only these are
     * stored by name.
     */
    public static final Set<String> DEFAULT_COMMUNITIES = Set.of(
            "public", "private", "community", "snmp", "snmpd", "admin", "default", "monitor", "manager", "cisco",
            "secret", "security", "read", "write", "readonly", "readwrite", "read-only", "read-write", "ro", "rw",
            "system", "test", "guest", "netman", "ilmi", "tivoli", "openview", "internal", "password", "access",
            "all private", "snmptrap", "snmp_trap", "trap", "cable-docsis", "mngt", "hp_admin", "0"
    );

    public static final String TYPE_COMMUNICATION = "Communication";
    public static final String TYPE_ENGINE_ID_PROBE = "Engine ID Probe";

    /*
     * A manager of version 3 asks an agent for its engine ID without a user name before its first request, and
     * scanners ask the same to learn what a device is. The tap reports these messages as a pair without a user name.
     */
    static final String TYPE = "CASE WHEN s.version = '3' AND s.user_name IS NULL THEN '" + TYPE_ENGINE_ID_PROBE
            + "' ELSE '" + TYPE_COMMUNICATION + "' END";

    private static final List<String> COUNTERS = List.of("read_requests", "write_requests", "responses",
            "error_responses", "notifications", "messages", "bytes_count");

    private static final List<String> AGENT_DETAILS = List.of("engine_id", "system_name", "system_description");

    private static final int TIME_LIMIT_MS = 30_000;

    private static final String TIME_RANGE =
            "s.bucket >= date_trunc('minute', :tr_from::timestamptz) AND s.bucket <= :tr_to ";

    private static final RowMapper<Pair> PAIR = (rs, ctx) -> new Pair(
            rs.getString("pair_key"),
            rs.getString("manager_address"),
            rs.getString("manager_mac"),
            rs.getString("agent_address"),
            rs.getString("agent_mac"),
            rs.getString("type"),
            rs.getString("version"),
            rs.getString("community_type"),
            rs.getString("community"),
            rs.getString("user_name"),
            rs.getString("security_level"),
            rs.getString("engine_id"),
            rs.getString("system_name"),
            rs.getString("system_description"),
            rs.getLong("read_requests"),
            rs.getLong("write_requests"),
            rs.getLong("responses"),
            rs.getLong("error_responses"),
            rs.getLong("notifications"),
            rs.getLong("messages"),
            rs.getLong("bytes_count"),
            new DateTime(rs.getTimestamp("first_seen")),
            new DateTime(rs.getTimestamp("last_seen"))
    );

    private final NzymeNode nzyme;

    public SNMP(Ethernet ethernet) {
        this.nzyme = ethernet.getNzyme();
    }

    public long count(TimeRange timeRange, Filters filters, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new SNMPFilters());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery("SELECT COUNT(*) FROM (" + pairs(filterFragment, "") + ") AS pairs")
                        .bindList("taps", taps)
                        .bindMap(filterFragment.bindings())
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .mapTo(Long.class)
                        .one()
        );
    }

    public List<Pair> find(TimeRange timeRange,
                           Filters filters,
                           OrderColumn orderColumn,
                           OrderDirection orderDirection,
                           int limit,
                           int offset,
                           List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new SNMPFilters());
        String order = "<order_column> <order_direction>, pair_key ASC ";

        String sql;
        if (orderColumn == OrderColumn.SYSTEM_NAME || readsAgentDetails(filterFragment)) {
            sql = "SELECT * FROM (" + pairs(filterFragment, "", true) + ") AS p " +
                    "ORDER BY " + order + "LIMIT :limit OFFSET :offset";
        } else {
            // What an agent says about itself is long text. It is only read for the pairs of the page.
            StringBuilder details = new StringBuilder();
            for (String column : AGENT_DETAILS) {
                details.append(latest("s", column)).append(" AS ").append(column).append(", ");
            }

            sql = "WITH page AS (" +
                    "SELECT p.*, ROW_NUMBER() OVER (ORDER BY " + order + ") AS position " +
                    "FROM (" + pairs(filterFragment, "", false) + ") AS p " +
                    "ORDER BY position LIMIT :limit OFFSET :offset) " +
                    "SELECT page.*, d.* FROM page CROSS JOIN LATERAL (" +
                    "SELECT " + details + "1 AS found FROM snmp_pairs AS s " +
                    "WHERE s.pair_key = page.pair_key AND s.tap_uuid = page.counted_by::uuid AND " + TIME_RANGE +
                    filterFragment.whereSql() + ") AS d ORDER BY page.position";
        }

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery(sql)
                        .bindList("taps", taps)
                        .bindMap(filterFragment.bindings())
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .define("order_column", orderColumn.getColumn())
                        .define("order_direction", orderDirection)
                        .map(PAIR)
                        .list()
        );
    }

    public Optional<Pair> findOne(String pairKey, TimeRange timeRange, List<UUID> taps) {
        if (taps.isEmpty()) {
            return Optional.empty();
        }

        FilterSqlFragment noFilters = FilterSqlFragment.create(" ", " ", Collections.emptyMap());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery(pairs(noFilters, "AND s.pair_key = :pair_key ", true))
                        .bindList("taps", taps)
                        .bind("pair_key", pairKey)
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .map(PAIR)
                        .findOne()
        );
    }

    public List<GenericIntegerHistogramEntry> messagesHistogram(TimeRange timeRange,
                                                                Bucketing.BucketingConfiguration bucketing,
                                                                Filters filters,
                                                                List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new SNMPFilters());

        String recorded = "(SELECT %s(s.bucket) FROM snmp_pairs AS s WHERE " + TIME_RANGE +
                "AND s.tap_uuid IN (<taps>))";

        /*
         * The minutes of the pairs of the list, each from the tap that counts the pair. The tap is compared as text
         * so that the rows are read once and matched by hash. With the index, the planner reads them pair by pair
         * whenever it expects few pairs, which takes several times as long.
         */
        boolean allRows = taps.size() == 1 && filterFragment.havingSql().isBlank();
        String counted = allRows ? "" : "AND (s.pair_key, s.tap_uuid::text) IN (" +
                "SELECT p.pair_key, p.counted_by FROM (" + pairs(filterFragment, "") + ") AS p) ";

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                BucketSeries.bind(handle.createQuery("WITH " +
                                BucketSeries.of(String.format(recorded, "MIN"), String.format(recorded, "MAX")) +
                                ", counted AS (SELECT " + BucketSeries.numberOf("s.bucket") + " AS i, " +
                                "SUM(s.messages) AS messages FROM snmp_pairs AS s CROSS JOIN series " +
                                matching(filterFragment, "") + counted + "GROUP BY 1) " +
                                "SELECT b.bucket AS bucket, " +
                                "LEAST(COALESCE(c.messages, 0), 2147483647)::int AS value " +
                                "FROM buckets AS b LEFT JOIN counted AS c ON c.i = b.i " +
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
        return countDistinct(side.column + "_address", timeRange, filters, taps);
    }

    // Next to each address: how many addresses of the other side it talks with, and the number of messages.
    public List<AddressCount> topAddresses(Side side,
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

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new SNMPFilters());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery("WITH pairs AS (" + pairs(filterFragment, "") + ") " +
                                "SELECT " + side.column + "_address AS key, MAX(" + side.column + "_mac) AS mac, " +
                                "COUNT(DISTINCT " + side.other + "_address) AS value1, " +
                                "COALESCE(SUM(messages), 0)::bigint AS value2 " +
                                "FROM pairs GROUP BY " + side.column + "_address " +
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
                        .map((rs, ctx) -> new AddressCount(rs.getString("key"), rs.getString("mac"),
                                rs.getLong("value1"), rs.getLong("value2")))
                        .list()
        );
    }

    public long countValues(Value value, TimeRange timeRange, Filters filters, List<UUID> taps) {
        return countDistinct(value.getColumn(), timeRange, filters, taps);
    }

    // Next to each value: the number of pairs that have it, and their number of messages.
    public List<StringNumberNumberAggregationResult> topValues(Value value,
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

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new SNMPFilters());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery("WITH pairs AS (" + pairs(filterFragment, "") + ") " +
                                "SELECT " + value.getColumn() + " AS key, COUNT(*) AS value1, " +
                                "COALESCE(SUM(messages), 0)::bigint AS value2 " +
                                "FROM pairs WHERE " + value.getColumn() + " IS NOT NULL " +
                                "GROUP BY " + value.getColumn() + " " +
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
                        .map((rs, ctx) -> StringNumberNumberAggregationResult.create(rs.getString("key"),
                                rs.getLong("value1"), rs.getLong("value2")))
                        .list()
        );
    }

    private long countDistinct(String column, TimeRange timeRange, Filters filters, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new SNMPFilters());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery("SELECT COUNT(DISTINCT " + column + ") FROM (" +
                                pairs(filterFragment, "") + ") AS pairs")
                        .bindList("taps", taps)
                        .bindMap(filterFragment.bindings())
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .mapTo(Long.class)
                        .one()
        );
    }

    private static boolean readsAgentDetails(FilterSqlFragment filterFragment) {
        return AGENT_DETAILS.stream().anyMatch(column -> filterFragment.havingSql().contains("b." + column));
    }

    private static String pairs(FilterSqlFragment filterFragment, String condition) {
        return pairs(filterFragment, condition, readsAgentDetails(filterFragment));
    }

    // One row per pair. The filters on what a pair adds up to are written for a group of rows, so there is one.
    private static String pairs(FilterSqlFragment filterFragment, String condition, boolean agentDetails) {
        StringBuilder columns = new StringBuilder();
        if (agentDetails) {
            for (String column : AGENT_DETAILS) {
                columns.append("MIN(b.").append(column).append(") AS ").append(column).append(", ");
            }
        }

        for (String counter : COUNTERS) {
            columns.append("SUM(b.").append(counter).append(")::bigint AS ").append(counter).append(", ");
        }

        return "SELECT b.pair_key, host(MIN(b.manager_address)) AS manager_address, " +
                "MAX(b.manager_mac) AS manager_mac, host(MIN(b.agent_address)) AS agent_address, " +
                "MAX(b.agent_mac) AS agent_mac, MIN(b.type) AS type, MIN(b.version) AS version, " +
                "MIN(b.community_type) AS community_type, MIN(b.community) AS community, " +
                "MIN(b.user_name) AS user_name, MIN(b.security_level) AS security_level, " +
                columns +
                "MIN(b.first_seen) AS first_seen, MAX(b.last_seen) AS last_seen, " +
                "MIN(b.tap_uuid::text) AS counted_by " +
                "FROM (" + countedByOneTap(filterFragment, condition, agentDetails) + ") AS b " +
                "GROUP BY b.pair_key HAVING 1=1 " + filterFragment.havingSql() + " ";
    }

    /*
     * Taps that see the same traffic each count it, so every pair is counted by one tap: the one that counted the
     * most messages of it in the time range. All values of the pair are the ones of that tap.
     */
    private static String countedByOneTap(FilterSqlFragment filterFragment, String condition, boolean agentDetails) {
        StringBuilder columns = new StringBuilder();
        if (agentDetails) {
            for (String column : AGENT_DETAILS) {
                columns.append(latestOfRows(column)).append(" AS ").append(column).append(", ");
            }
        }

        for (String counter : COUNTERS) {
            columns.append("SUM(s.").append(counter).append(") AS ").append(counter).append(", ");
        }

        return "SELECT DISTINCT ON (g.pair_key) g.* FROM (" +
                "SELECT s.pair_key, s.tap_uuid, MAX(s.bucket) AS bucket, " +
                "MIN(s.manager_address) AS manager_address, MAX(s.manager_mac) AS manager_mac, " +
                "MIN(s.agent_address) AS agent_address, MAX(s.agent_mac) AS agent_mac, " +
                "MIN(" + TYPE + ") AS type, MIN(s.version) AS version, " +
                "MIN(s.community_type) AS community_type, MIN(" + COMMUNITY + ") AS community, " +
                "MIN(s.user_name) AS user_name, MIN(s.security_level) AS security_level, " + columns +
                "MIN(s.first_seen) AS first_seen, MAX(s.last_seen) AS last_seen " +
                "FROM snmp_pairs AS s " + matching(filterFragment, condition) +
                "GROUP BY s.pair_key, s.tap_uuid) AS g " +
                "ORDER BY g.pair_key, g.messages DESC, g.tap_uuid";
    }

    private static String matching(FilterSqlFragment filterFragment, String condition) {
        return "WHERE " + TIME_RANGE + "AND s.tap_uuid IN (<taps>) " + condition + filterFragment.whereSql() + " ";
    }

    /*
     * What the agent said last, over many rows without sorting them: arrays compare by their first element first, and
     * the minute is written so that it sorts as text.
     */
    private static String latestOfRows(String column) {
        return "(MAX(ARRAY[to_char(s.bucket AT TIME ZONE 'UTC', 'YYYYMMDDHH24MI'), s." + column + "::text]) " +
                "FILTER (WHERE s." + column + " IS NOT NULL))[2]";
    }

    // What the agent said last. The filters test the same value.
    static String latest(String alias, String column) {
        return "(array_agg(" + alias + "." + column + " ORDER BY " + alias + ".bucket DESC) " +
                "FILTER (WHERE " + alias + "." + column + " IS NOT NULL))[1]";
    }

}
