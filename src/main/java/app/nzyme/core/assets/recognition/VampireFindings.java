package app.nzyme.core.assets.recognition;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.AssetManager;
import app.nzyme.core.assets.recognition.db.RecognitionExclusionEntry;
import app.nzyme.core.assets.recognition.definitions.DeviceDefinition;
import app.nzyme.core.assets.recognition.definitions.DeviceDefinitions;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.FilterOperator;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.core.util.filters.GeneratedSql;
import app.nzyme.core.util.filters.SqlFilterProvider;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.Query;
import org.joda.time.DateTime;

import java.util.*;

import static app.nzyme.core.util.filters.FilterSql.*;

public class VampireFindings {

    // Activity of an hour can arrive late, from the journal of a tap.
    private static final int HOURS_LOOKBACK = 48;

    public enum Order {

        FIRST_SEEN("f.first_seen_at"),
        LAST_SEEN(LAST_SEEN_SQL),
        MAC("f.mac"),
        VAMPIRE("lower(f.definition_name)"),
        CATEGORY("lower(f.category_name)");

        private final String sql;

        Order(String sql) {
            this.sql = sql;
        }

    }

    public enum Alerting { ALERTING, OFF, OUT_OF_SCOPE, EXCLUDED }

    public record Finding(UUID uuid,
                          String mac,
                          @Nullable UUID assetUuid,
                          boolean assetActive,
                          @Nullable String hostname,
                          String definitionId,
                          String definitionName,
                          String categoryId,
                          String categoryName,
                          @Nullable String vendor,
                          int score,
                          DateTime firstSeenAt,
                          DateTime lastSeenAt,
                          @Nullable DateTime endedAt,
                          @Nullable String endReason,
                          @Nullable Alerting alerting) {

        public boolean active() {
            return endedAt == null;
        }

    }

    public static class FilterFields implements SqlFilterProvider {

        @Override
        public GeneratedSql buildSql(String bindId, String fieldName, FilterOperator operator) {
            return switch (fieldName) {
                case "mac" -> GeneratedSql.create(macAddressMatch(bindId, "f.mac", operator), "");
                case "hostname" -> GeneratedSql.create(stringMatch(bindId, "f.hostname", operator), "");
                case "vampire" -> GeneratedSql.create(stringMatch(bindId, "f.definition_name", operator), "");
                case "category" -> GeneratedSql.create(stringMatch(bindId, "f.category_name", operator), "");
                case "vendor" -> GeneratedSql.create(stringMatch(bindId, "f.vendor", operator), "");
                case "is_recognized" -> GeneratedSql.create(booleanMatch(bindId, "(f.ended_at IS NULL)", operator), "");
                default -> throw new RuntimeException("Unknown field name [" + fieldName + "].");
            };
        }

    }

    private static final String LAST_SEEN_SQL = "(CASE WHEN f.ended_at IS NULL AND a.last_seen IS NOT NULL " +
            "THEN GREATEST(a.last_seen, f.last_seen_at) ELSE f.last_seen_at END)";

    private static final String ASSET_LAST_SEEN_SQL = "(SELECT a.last_seen FROM assets AS a " +
            "WHERE a.organization_id = f.organization_id AND a.tenant_id = f.tenant_id AND a.mac = f.mac)";

    private final NzymeNode nzyme;
    private final DeviceRecognition recognition;

    public VampireFindings(NzymeNode nzyme, DeviceRecognition recognition) {
        this.nzyme = nzyme;
        this.recognition = recognition;
    }

    /*
     * The three writers below run in the transaction of the evaluation, after the recognitions they follow were
     * written, and for the same assets in the same order.
     */

    public void confirm(Handle handle, UUID organizationId, UUID tenantId, String mac, DeviceDefinition definition,
                        String categoryName, int score, String evidenceJson) {
        handle.createUpdate("INSERT INTO assets_vampire_findings(uuid, organization_id, tenant_id, mac, " +
                        "definition_id, definition_name, category_id, category_name, vendor, hostname, score, " +
                        "threshold, evidence, first_seen_at, last_seen_at, last_confirmed_at, created_at, updated_at) " +
                        "SELECT :uuid, a.organization_id, a.tenant_id, a.mac, :definition_id, :definition_name, " +
                        ":category_id, :category_name, :vendor, (SELECT h.hostname FROM assets_hostnames AS h " +
                        "WHERE h.asset_id = a.id ORDER BY h.last_seen DESC, h.hostname ASC LIMIT 1), :score, " +
                        ":threshold, :evidence::jsonb, NOW(), a.last_seen, " +
                        "NOW(), NOW(), NOW() FROM assets AS a WHERE a.organization_id = :organization_id " +
                        "AND a.tenant_id = :tenant_id AND a.mac = :mac " +
                        "ON CONFLICT (organization_id, tenant_id, mac, definition_id) DO UPDATE SET " +
                        "definition_name = EXCLUDED.definition_name, category_id = EXCLUDED.category_id, " +
                        "category_name = EXCLUDED.category_name, vendor = EXCLUDED.vendor, " +
                        "hostname = COALESCE(EXCLUDED.hostname, assets_vampire_findings.hostname), " +
                        "score = EXCLUDED.score, threshold = EXCLUDED.threshold, evidence = EXCLUDED.evidence, " +
                        "last_seen_at = GREATEST(assets_vampire_findings.last_seen_at, " +
                        "(SELECT a.last_seen FROM assets AS a WHERE a.organization_id = EXCLUDED.organization_id " +
                        "AND a.tenant_id = EXCLUDED.tenant_id AND a.mac = EXCLUDED.mac)), " +
                        "last_confirmed_at = NOW(), ended_at = NULL, end_reason = NULL, updated_at = NOW()")
                .bind("uuid", UUID.randomUUID())
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("mac", mac)
                .bind("definition_id", definition.id())
                .bind("definition_name", definition.name())
                .bind("category_id", definition.categoryId())
                .bind("category_name", categoryName)
                .bind("vendor", definition.vendor())
                .bind("score", score)
                .bind("threshold", definition.threshold())
                .bind("evidence", evidenceJson)
                .execute();
    }

    public void end(Handle handle, UUID organizationId, UUID tenantId, String mac, String definitionId,
                    RecognitionEvaluator.EndReason reason) {
        handle.createUpdate("UPDATE assets_vampire_findings AS f SET ended_at = NOW(), end_reason = :reason, " +
                        "last_seen_at = GREATEST(f.last_seen_at, COALESCE(" + ASSET_LAST_SEEN_SQL + ", f.last_seen_at)), " +
                        "updated_at = NOW() WHERE f.organization_id = :organization_id AND f.tenant_id = :tenant_id " +
                        "AND f.mac = :mac AND f.definition_id = :definition_id AND f.ended_at IS NULL")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("mac", mac)
                .bind("definition_id", definitionId)
                .bind("reason", reason.name())
                .execute();
    }

    // Read tap by tap: the hour comes last in the index of the activity, behind the tap.
    public void recordHours(UUID organizationId, UUID tenantId) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("INSERT INTO assets_vampire_finding_hours(finding_id, organization_id, tenant_id, " +
                                "bucket) SELECT DISTINCT f.id, f.organization_id, f.tenant_id, act.bucket " +
                                "FROM assets_vampire_findings AS f " +
                                "JOIN taps AS t ON t.organization_id = f.organization_id AND t.tenant_id = f.tenant_id " +
                                "JOIN assets_activity AS act " +
                                "ON act.organization_id = f.organization_id AND act.tenant_id = f.tenant_id " +
                                "AND act.mac = f.mac AND act.tap_uuid = t.uuid " +
                                "AND act.bucket >= NOW() - make_interval(hours => :lookback) " +
                                "WHERE f.organization_id = :organization_id AND f.tenant_id = :tenant_id " +
                                "AND (f.ended_at IS NULL OR f.ended_at >= NOW() - make_interval(hours => :lookback)) " +
                                "AND act.bucket + interval '1 hour' > f.first_seen_at " +
                                "AND (f.ended_at IS NULL OR act.bucket <= f.ended_at) " +
                                "ORDER BY f.id, act.bucket ON CONFLICT DO NOTHING")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("lookback", HOURS_LOOKBACK)
                        .execute()
        );
    }

    // An asset that was last seen before its vampire was recognized, because the definition came later, counts
    // by when it was seen.
    private static String matching(FilterSqlFragment filter) {
        return "FROM assets_vampire_findings AS f LEFT JOIN assets AS a ON a.organization_id = f.organization_id " +
                "AND a.tenant_id = f.tenant_id AND a.mac = f.mac WHERE f.organization_id = :organization_id " +
                "AND f.tenant_id = :tenant_id AND LEAST(f.first_seen_at, " + LAST_SEEN_SQL + ") <= :tr_to " +
                "AND " + LAST_SEEN_SQL + " >= :tr_from " + filter.whereSql();
    }

    private static Query bound(Query query, UUID organizationId, UUID tenantId, TimeRange timeRange,
                               FilterSqlFragment filter) {
        return query.bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("tr_from", timeRange.from())
                .bind("tr_to", timeRange.to())
                .bindMap(filter.bindings());
    }

    public long count(UUID organizationId, UUID tenantId, TimeRange timeRange, Filters filters) {
        FilterSqlFragment filter = FilterSql.generate(filters, new FilterFields());

        return nzyme.getDatabase().withHandle(handle ->
                bound(handle.createQuery("SELECT COUNT(*) " + matching(filter)), organizationId, tenantId, timeRange,
                        filter).mapTo(Long.class).one());
    }

    public List<Finding> findAll(UUID organizationId, UUID tenantId, TimeRange timeRange, Filters filters,
                                 Order order, OrderDirection direction, int limit, int offset) {
        FilterSqlFragment filter = FilterSql.generate(filters, new FilterFields());

        return list(organizationId, tenantId, timeRange, filter, "",
                order.sql + " " + direction + ", f.id DESC", limit, offset);
    }

    public long countNewest(UUID organizationId, UUID tenantId, TimeRange timeRange, Filters filters) {
        FilterSqlFragment filter = FilterSql.generate(filters, new FilterFields());

        return nzyme.getDatabase().withHandle(handle ->
                bound(handle.createQuery("SELECT COUNT(*) " + matching(filter) + NEWEST), organizationId, tenantId,
                        timeRange, filter).mapTo(Long.class).one());
    }

    public List<Finding> findNewest(UUID organizationId, UUID tenantId, TimeRange timeRange, Filters filters,
                                    int limit, int offset) {
        FilterSqlFragment filter = FilterSql.generate(filters, new FilterFields());

        return list(organizationId, tenantId, timeRange, filter, NEWEST, "f.first_seen_at DESC, f.id DESC", limit, offset);
    }

    public long countDisappeared(UUID organizationId, UUID tenantId, TimeRange timeRange, Filters filters) {
        FilterSqlFragment filter = FilterSql.generate(filters, new FilterFields());

        return nzyme.getDatabase().withHandle(handle ->
                bound(handle.createQuery("SELECT COUNT(*) " + matching(filter) + DISAPPEARED), organizationId, tenantId,
                        timeRange, filter).mapTo(Long.class).one());
    }

    public List<Finding> findDisappeared(UUID organizationId, UUID tenantId, TimeRange timeRange, Filters filters,
                                         int limit, int offset) {
        FilterSqlFragment filter = FilterSql.generate(filters, new FilterFields());

        return list(organizationId, tenantId, timeRange, filter, DISAPPEARED,
                LAST_SEEN_SQL + " DESC, f.id DESC", limit, offset);
    }

    private static final String NEWEST = "AND f.first_seen_at >= :tr_from AND f.first_seen_at <= :tr_to ";

    private static final String DISAPPEARED = "AND (f.ended_at IS NOT NULL OR a.id IS NULL OR NOT " +
            AssetManager.ACTIVE_CONDITION + ") ";

    private List<Finding> list(UUID organizationId, UUID tenantId, TimeRange timeRange, FilterSqlFragment filter,
                               String condition, String order, int limit, int offset) {
        return nzyme.getDatabase().withHandle(handle -> {
            List<Finding> rows = bound(handle.createQuery("SELECT f.uuid, f.mac, a.uuid AS asset_uuid, " +
                            "COALESCE(f.ended_at IS NULL AND " + AssetManager.ACTIVE_CONDITION + ", false) AS is_active, " +
                            "COALESCE((SELECT h.hostname FROM assets_hostnames AS h WHERE h.asset_id = a.id " +
                            "ORDER BY h.last_seen DESC, h.hostname ASC LIMIT 1), f.hostname) AS hostname, " +
                            "f.definition_id, f.definition_name, f.category_id, f.category_name, f.vendor, f.score, " +
                            "f.first_seen_at, " + LAST_SEEN_SQL + " AS last_seen, f.ended_at, f.end_reason " +
                            matching(filter) + condition + "ORDER BY " + order + " LIMIT :limit OFFSET :offset"),
                    organizationId, tenantId, timeRange, filter)
                    .bind("limit", limit)
                    .bind("offset", offset)
                    .map((rs, ctx) -> new Finding(
                            UUID.fromString(rs.getString("uuid")),
                            rs.getString("mac"),
                            rs.getString("asset_uuid") == null ? null : UUID.fromString(rs.getString("asset_uuid")),
                            rs.getBoolean("is_active"),
                            rs.getString("hostname"),
                            rs.getString("definition_id"),
                            rs.getString("definition_name"),
                            rs.getString("category_id"),
                            rs.getString("category_name"),
                            rs.getString("vendor"),
                            rs.getInt("score"),
                            new DateTime(rs.getTimestamp("first_seen_at")),
                            new DateTime(rs.getTimestamp("last_seen")),
                            rs.getTimestamp("ended_at") == null ? null : new DateTime(rs.getTimestamp("ended_at")),
                            rs.getString("end_reason"),
                            null))
                    .list();

            return withAlerting(handle, organizationId, tenantId, rows);
        });
    }

    // Decided as the alerting itself decides, in the same order. A finding that ended raises nothing.
    private List<Finding> withAlerting(Handle handle, UUID organizationId, UUID tenantId, List<Finding> findings) {
        if (findings.stream().noneMatch(Finding::active)) {
            return findings;
        }

        RecognitionSettings.TenantSettings settings = recognition.settings().load(handle, organizationId, tenantId);
        Map<RecognitionExclusionEntry, RecognitionExclusionMatcher> exclusions =
                recognition.exclusions().compileAlertExclusions(handle, organizationId, tenantId);
        Optional<DeviceDefinitions> catalog = recognition.catalog();

        boolean needsNetworks = exclusions.values().stream().anyMatch(RecognitionExclusionMatcher::needsAddresses);
        Set<String> macs = new TreeSet<>();
        for (Finding f : findings) {
            if (f.active()) {
                macs.add(f.mac());
                needsNetworks |= settings.alerting(f.definitionId(), f.categoryId()).scope()
                        == RecognitionSettings.AlertScope.SEGMENTS;
            }
        }

        Map<String, DeviceRecognition.AssetNetwork> networks = needsNetworks
                ? recognition.networksOf(handle, organizationId, tenantId, macs) : Map.of();

        List<Finding> result = new ArrayList<>();
        for (Finding f : findings) {
            if (!f.active()) {
                result.add(f);
                continue;
            }

            RecognitionSettings.Alerting setting = settings.alerting(f.definitionId(), f.categoryId());
            DeviceRecognition.AssetNetwork network = networks.getOrDefault(f.mac(), DeviceRecognition.AssetNetwork.NONE);

            List<String> ancestors = new ArrayList<>();
            catalog.ifPresent(c -> c.ancestors(f.definitionId()).forEach(ancestor -> ancestors.add(ancestor.id())));

            Alerting alerting;
            if (!setting.enabled()) {
                alerting = Alerting.OFF;
            } else if (setting.scope() == RecognitionSettings.AlertScope.SEGMENTS
                    && Collections.disjoint(setting.segments(), network.segments())) {
                alerting = Alerting.OUT_OF_SCOPE;
            } else if (RecognitionExclusions.covering(exclusions, f.definitionId(), f.categoryId(), ancestors,
                    f.mac(), network).isPresent()) {
                alerting = Alerting.EXCLUDED;
            } else {
                alerting = Alerting.ALERTING;
            }

            result.add(new Finding(f.uuid(), f.mac(), f.assetUuid(), f.assetActive(), f.hostname(),
                    f.definitionId(), f.definitionName(), f.categoryId(), f.categoryName(), f.vendor(), f.score(),
                    f.firstSeenAt(), f.lastSeenAt(), f.endedAt(), f.endReason(), alerting));
        }

        return result;
    }

    public Map<DateTime, Integer> activeHistogram(UUID organizationId, UUID tenantId, TimeRange timeRange) {
        String unit = Bucketing.getConfig(timeRange).type() == Bucketing.Type.DAY ? "day" : "hour";

        Map<DateTime, Integer> histogram = new TreeMap<>();
        nzyme.getDatabase().useHandle(handle ->
                handle.createQuery("WITH counted AS (SELECT date_trunc(:unit, h.bucket) AS bucket, " +
                                "COUNT(DISTINCT f.mac) AS value FROM assets_vampire_finding_hours AS h " +
                                "JOIN assets_vampire_findings AS f ON f.id = h.finding_id " +
                                "WHERE h.organization_id = :organization_id AND h.tenant_id = :tenant_id " +
                                "AND h.bucket >= date_trunc('hour', :tr_from::timestamptz) AND h.bucket <= :tr_to " +
                                "GROUP BY 1) " +
                                "SELECT s.bucket, COALESCE(c.value, 0) AS value FROM generate_series(" +
                                "(SELECT MIN(bucket) FROM counted), date_trunc(:unit, LEAST(:tr_to::timestamptz, NOW())), " +
                                "CASE WHEN :unit = 'day' THEN interval '1 day' ELSE interval '1 hour' END) AS s(bucket) " +
                                "LEFT JOIN counted AS c ON c.bucket = s.bucket ORDER BY s.bucket")
                        .bind("unit", unit)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("tr_from", timeRange.from())
                        .bind("tr_to", timeRange.to())
                        .map((rs, ctx) -> Map.entry(new DateTime(rs.getTimestamp("bucket")), rs.getInt("value")))
                        .forEach(entry -> histogram.put(entry.getKey(), entry.getValue()))
        );

        return histogram;
    }

}
