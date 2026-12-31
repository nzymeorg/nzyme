package app.nzyme.core.dot11.bandits;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.StatementTimeLimit;
import app.nzyme.core.util.TimeRange;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.Query;
import org.joda.time.DateTime;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class DeviceRecognitions {

    public static final int MAX_PER_REPORT = 2000;
    public static final int MAX_DEVICES_OF_BSSID = 100;
    public static final int MAX_BANDIT_BSSIDS = 500;

    public static final String DEFINITIONS_BINDING = "wifi_device_definitions";
    public static final String DEFINITIONS_ROWS = "JSONB_TO_RECORDSET(:" + DEFINITIONS_BINDING + "::jsonb) " +
            "AS d(id text, name text, category text, bandit boolean)";

    static final int TIME_LIMIT_MS = 30_000;

    private static final int WRITE_INTERVAL_SECONDS = 60;

    private static final ObjectMapper OM = JsonMapper.builder().build();

    private final NzymeNode nzyme;

    public record New(String bssid, String definitionId, String ruleId, List<BanditMatcher.Evidence> evidence) { }

    public record OfBssid(String definitionId,
                          @Nullable String ruleId,
                          List<BanditMatcher.Evidence> evidence,
                          int tapCount,
                          DateTime firstSeen,
                          DateTime lastSeen) { }

    public record OfDefinition(String bssid, int tapCount, DateTime firstSeen, DateTime lastSeen) { }

    public record DeviceCount(BanditDefinition definition, long bssids) { }

    public record CategoryCount(String category, long bssids, long banditBssids) { }

    public record Summary(long recognizedBssids,
                          long banditBssids,
                          List<DeviceCount> devices,
                          List<CategoryCount> categories,
                          Map<String, List<String>> bssidsOfBandits) {

        public static Summary empty() {
            return new Summary(0, 0, List.of(), List.of(), Map.of());
        }

    }

    public enum OrderColumn {

        BSSID("bssid"),
        TAP_COUNT("tap_count"),
        FIRST_SEEN("first_seen"),
        LAST_SEEN("last_seen");

        private final String columnName;

        OrderColumn(String columnName) {
            this.columnName = columnName;
        }

    }

    public DeviceRecognitions(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    void record(Handle handle, UUID tapUuid, Collection<New> recognitions, DateTime at) {
        if (recognitions.isEmpty()) {
            return;
        }

        List<String> bssids = new ArrayList<>(recognitions.size());
        List<String> definitions = new ArrayList<>(recognitions.size());
        List<String> rules = new ArrayList<>(recognitions.size());
        List<String> evidence = new ArrayList<>(recognitions.size());
        // Two reports of a tap that are stored at the same time lock its rows in the same order.
        List<New> ordered = recognitions.stream()
                .sorted(Comparator.comparing(New::bssid).thenComparing(New::definitionId))
                .toList();

        for (New recognition : ordered) {
            bssids.add(recognition.bssid());
            definitions.add(recognition.definitionId());
            rules.add(recognition.ruleId());
            evidence.add(OM.writeValueAsString(recognition.evidence()));
        }

        handle.createUpdate("INSERT INTO dot11_device_recognitions AS r(tap_uuid, bssid, definition_id, rule_id, " +
                        "evidence, first_seen, last_seen) " +
                        "SELECT :tap_uuid, n.bssid, n.definition_id, n.rule_id, CAST(n.evidence AS jsonb), :at, :at " +
                        "FROM UNNEST(:bssids, :definitions, :rules, :evidence) " +
                        "AS n(bssid, definition_id, rule_id, evidence) " +
                        "ON CONFLICT (bssid, tap_uuid, definition_id) DO UPDATE SET " +
                        "first_seen = LEAST(r.first_seen, EXCLUDED.first_seen), " +
                        "last_seen = GREATEST(r.last_seen, EXCLUDED.last_seen), " +
                        "rule_id = CASE WHEN EXCLUDED.last_seen >= r.last_seen THEN EXCLUDED.rule_id " +
                        "ELSE r.rule_id END, " +
                        "evidence = CASE WHEN EXCLUDED.last_seen >= r.last_seen THEN EXCLUDED.evidence " +
                        "ELSE r.evidence END " +
                        "WHERE EXCLUDED.last_seen > r.last_seen + :write_interval * INTERVAL '1 second' " +
                        "OR EXCLUDED.first_seen < r.first_seen")
                .bind("tap_uuid", tapUuid)
                .bind("at", at)
                .bindArray("bssids", String.class, bssids)
                .bindArray("definitions", String.class, definitions)
                .bindArray("rules", String.class, rules)
                .bindArray("evidence", String.class, evidence)
                .bind("write_interval", WRITE_INTERVAL_SECONDS)
                .execute();
    }

    // Returns one more than MAX_DEVICES_OF_BSSID when there are more, so that a caller can tell.
    public List<OfBssid> findOfBssid(String bssid, TimeRange timeRange, List<UUID> taps) {
        if (taps.isEmpty()) {
            return List.of();
        }

        return StatementTimeLimit.run(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery("SELECT DISTINCT ON (definition_id) definition_id, rule_id, evidence, " +
                                "COUNT(*) OVER (PARTITION BY definition_id) AS tap_count, " +
                                "MIN(first_seen) OVER (PARTITION BY definition_id) AS first_seen, " +
                                "MAX(last_seen) OVER (PARTITION BY definition_id) AS last_seen " +
                                "FROM dot11_device_recognitions WHERE bssid = :bssid AND tap_uuid IN (<taps>) " +
                                "AND last_seen >= :from AND first_seen <= :to " +
                                "ORDER BY definition_id, dot11_device_recognitions.last_seen DESC LIMIT :limit")
                        .bind("bssid", bssid)
                        .bindList("taps", taps)
                        .bind("from", timeRange.from())
                        .bind("to", timeRange.to())
                        .bind("limit", MAX_DEVICES_OF_BSSID + 1)
                        .map((rs, ctx) -> new OfBssid(
                                rs.getString("definition_id"),
                                rs.getString("rule_id"),
                                evidence(rs.getString("evidence")),
                                rs.getInt("tap_count"),
                                new DateTime(rs.getTimestamp("first_seen")),
                                new DateTime(rs.getTimestamp("last_seen"))
                        ))
                        .list()
        );
    }

    public Map<String, List<String>> findDefinitionsOfBssids(Collection<String> bssids,
                                                             TimeRange timeRange,
                                                             List<UUID> taps) {
        if (bssids.isEmpty() || taps.isEmpty()) {
            return Map.of();
        }

        Map<String, List<String>> definitions = new HashMap<>();
        StatementTimeLimit.run(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery("SELECT DISTINCT bssid, definition_id FROM dot11_device_recognitions " +
                                "WHERE bssid = ANY(:bssids) AND tap_uuid IN (<taps>) " +
                                "AND last_seen >= :from AND first_seen <= :to LIMIT :limit")
                        .bindArray("bssids", String.class, List.copyOf(bssids))
                        .bindList("taps", taps)
                        .bind("from", timeRange.from())
                        .bind("to", timeRange.to())
                        .bind("limit", bssids.size() * MAX_DEVICES_OF_BSSID)
                        .map((rs, ctx) -> definitions
                                .computeIfAbsent(rs.getString("bssid"), b -> new ArrayList<>())
                                .add(rs.getString("definition_id")))
                        .list()
        );

        return definitions;
    }

    public long countOfDefinition(String definitionId, TimeRange timeRange, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery("SELECT COUNT(DISTINCT bssid) FROM dot11_device_recognitions " +
                                "WHERE definition_id = :definition_id AND tap_uuid IN (<taps>) " +
                                "AND last_seen >= :from AND first_seen <= :to")
                        .bind("definition_id", definitionId)
                        .bindList("taps", taps)
                        .bind("from", timeRange.from())
                        .bind("to", timeRange.to())
                        .mapTo(Long.class)
                        .one()
        );
    }

    public List<OfDefinition> findOfDefinition(String definitionId,
                                               TimeRange timeRange,
                                               List<UUID> taps,
                                               OrderColumn orderColumn,
                                               OrderDirection orderDirection,
                                               int limit,
                                               int offset) {
        if (taps.isEmpty()) {
            return List.of();
        }

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle ->
                handle.createQuery("SELECT bssid, COUNT(*) AS tap_count, MIN(first_seen) AS first_seen, " +
                                "MAX(last_seen) AS last_seen FROM dot11_device_recognitions " +
                                "WHERE definition_id = :definition_id AND tap_uuid IN (<taps>) " +
                                "AND last_seen >= :from AND first_seen <= :to GROUP BY bssid " +
                                "ORDER BY <order_column> <order_direction>, bssid ASC " +
                                "LIMIT :limit OFFSET :offset")
                        .define("order_column", orderColumn.columnName)
                        .define("order_direction", orderDirection)
                        .bind("definition_id", definitionId)
                        .bindList("taps", taps)
                        .bind("from", timeRange.from())
                        .bind("to", timeRange.to())
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .map((rs, ctx) -> new OfDefinition(
                                rs.getString("bssid"),
                                rs.getInt("tap_count"),
                                new DateTime(rs.getTimestamp("first_seen")),
                                new DateTime(rs.getTimestamp("last_seen"))
                        ))
                        .list()
        );
    }

    // The condition is SQL over the definitions as "d". It is written by the caller, never taken from a request.
    public String[] findDefinitionIds(BanditDefinitions definitions,
                                      String condition,
                                      @Nullable String valueBinding,
                                      @Nullable Object value) {
        if (definitions.definitions().isEmpty()) {
            return new String[0];
        }

        return StatementTimeLimit.run(nzyme.getDatabase(), TIME_LIMIT_MS, handle -> {
            Query query = handle.createQuery("SELECT d.id FROM " + DEFINITIONS_ROWS + " WHERE " + condition)
                    .bind(DEFINITIONS_BINDING, definitionRows(definitions.definitions()));
            if (valueBinding != null) {
                query.bind(valueBinding, value);
            }

            return query.mapTo(String.class).list().toArray(new String[0]);
        });
    }

    public static String definitionRows(Collection<BanditDefinition> definitions) {
        ArrayNode rows = OM.createArrayNode();
        for (BanditDefinition definition : definitions) {
            ObjectNode row = rows.addObject();
            row.put("id", definition.id());
            row.put("name", definition.name());
            row.put("category", definition.category());
            row.put("bandit", definition.bandit());
        }

        return rows.toString();
    }

    public Summary summarize(BanditDefinitions definitions, TimeRange timeRange, List<UUID> taps) {
        if (taps.isEmpty() || definitions.definitions().isEmpty()) {
            return Summary.empty();
        }

        record Row(@Nullable String definitionId, @Nullable String category, @Nullable Boolean bandit, long bssids,
                   boolean ofDefinition, boolean ofCategory, boolean ofBandit) { }

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), TIME_LIMIT_MS, handle -> {
            List<Row> rows = handle.createQuery("SELECT r.definition_id, d.category, d.bandit, " +
                            "COUNT(DISTINCT r.bssid) AS bssids, GROUPING(r.definition_id) = 0 AS of_definition, " +
                            "GROUPING(d.category) = 0 AS of_category, GROUPING(d.bandit) = 0 AS of_bandit " +
                            "FROM dot11_device_recognitions AS r JOIN " + DEFINITIONS_ROWS + " " +
                            "ON d.id = r.definition_id WHERE r.tap_uuid IN (<taps>) " +
                            "AND r.last_seen >= :from AND r.first_seen <= :to " +
                            "GROUP BY GROUPING SETS ((r.definition_id), (d.category), (d.category, d.bandit), " +
                            "(d.bandit), ())")
                    .bind(DEFINITIONS_BINDING, definitionRows(definitions.definitions()))
                    .bindList("taps", taps)
                    .bind("from", timeRange.from())
                    .bind("to", timeRange.to())
                    .map((rs, ctx) -> new Row(rs.getString("definition_id"), rs.getString("category"),
                            (Boolean) rs.getObject("bandit"), rs.getLong("bssids"), rs.getBoolean("of_definition"),
                            rs.getBoolean("of_category"), rs.getBoolean("of_bandit")))
                    .list();

            long recognized = 0;
            long bandits = 0;
            List<DeviceCount> devices = new ArrayList<>();
            Map<String, Long> ofCategory = new HashMap<>();
            Map<String, Long> banditsOfCategory = new HashMap<>();

            for (Row row : rows) {
                String category = row.category() == null ? "" : row.category();

                if (row.ofDefinition()) {
                    definitions.definition(row.definitionId())
                            .ifPresent(definition -> devices.add(new DeviceCount(definition, row.bssids())));
                } else if (row.ofCategory() && row.ofBandit()) {
                    if (Boolean.TRUE.equals(row.bandit())) {
                        banditsOfCategory.put(category, row.bssids());
                    }
                } else if (row.ofCategory()) {
                    ofCategory.put(category, row.bssids());
                } else if (row.ofBandit()) {
                    if (Boolean.TRUE.equals(row.bandit())) {
                        bandits = row.bssids();
                    }
                } else {
                    recognized = row.bssids();
                }
            }

            devices.sort(Comparator.comparing((DeviceCount d) -> -d.bssids())
                    .thenComparing(d -> d.definition().name().toLowerCase())
                    .thenComparing(d -> d.definition().id()));

            List<CategoryCount> categories = ofCategory.entrySet().stream()
                    .map(c -> new CategoryCount(c.getKey(), c.getValue(),
                            banditsOfCategory.getOrDefault(c.getKey(), 0L)))
                    .sorted(Comparator.comparing((CategoryCount c) -> -c.bssids())
                            .thenComparing(c -> c.category().toLowerCase()))
                    .toList();

            List<String> banditIds = devices.stream()
                    .filter(d -> d.definition().bandit())
                    .map(d -> d.definition().id())
                    .toList();

            Map<String, List<String>> bssidsOfBandits = new HashMap<>();
            if (!banditIds.isEmpty()) {
                handle.createQuery("SELECT definition_id, bssid, MAX(last_seen) AS last_seen " +
                                "FROM dot11_device_recognitions WHERE definition_id = ANY(:definitions) " +
                                "AND tap_uuid IN (<taps>) AND last_seen >= :from AND first_seen <= :to " +
                                "GROUP BY definition_id, bssid ORDER BY last_seen DESC, bssid ASC, " +
                                "definition_id ASC LIMIT :limit")
                        .bindArray("definitions", String.class, banditIds)
                        .bindList("taps", taps)
                        .bind("from", timeRange.from())
                        .bind("to", timeRange.to())
                        .bind("limit", MAX_BANDIT_BSSIDS)
                        .map((rs, ctx) -> bssidsOfBandits
                                .computeIfAbsent(rs.getString("definition_id"), d -> new ArrayList<>())
                                .add(rs.getString("bssid")))
                        .list();
            }

            return new Summary(recognized, bandits, devices, categories, bssidsOfBandits);
        });
    }

    private static List<BanditMatcher.Evidence> evidence(@Nullable String json) {
        if (json == null) {
            return List.of();
        }

        try {
            return OM.readValue(json, new TypeReference<>() { });
        } catch (JacksonException e) {
            return List.of();
        }
    }

}
