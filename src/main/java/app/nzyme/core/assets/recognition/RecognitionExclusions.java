package app.nzyme.core.assets.recognition;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.recognition.db.RecognitionExclusionEntry;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.Filters;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.Query;
import org.joda.time.DateTime;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

public class RecognitionExclusions {

    private static final Logger LOG = LogManager.getLogger(RecognitionExclusions.class);

    private static final int IMPACT_SAMPLE_SIZE = 25;
    public static final int IMPACT_MAX_CHECKED_ASSETS = 10_000;

    private static final ObjectMapper OM = JsonMapper.builder().build();

    private final NzymeNode nzyme;
    private final DeviceRecognition recognition;

    public RecognitionExclusions(NzymeNode nzyme, DeviceRecognition recognition) {
        this.nzyme = nzyme;
        this.recognition = recognition;
    }

    public record Criteria(String effect,
                           @Nullable String mac,
                           @Nullable String addressCidr,
                           @Nullable UUID segmentUuid,
                           @Nullable List<String> definitionIds,
                           @Nullable List<String> categoryIds) {

        public Criteria normalized() {
            RecognitionExclusionMatcher matcher = matcher();

            return new Criteria(
                    matcher.effect().name(),
                    matcher.mac(),
                    matcher.cidr() == null ? null : matcher.cidr().toString(),
                    segmentUuid,
                    RecognitionExclusionMatcher.normalizeTargets(definitionIds),
                    RecognitionExclusionMatcher.normalizeTargets(categoryIds)
            );
        }

        public RecognitionExclusionMatcher matcher() {
            return RecognitionExclusionMatcher.create(effect, mac, addressCidr, segmentUuid, definitionIds, categoryIds);
        }

    }

    public enum OrderColumn {

        NAME("name"),
        ENABLED("enabled"),
        EFFECT("effect"),
        MAC("mac"),
        ADDRESS_CIDR("address_cidr"),
        LAST_MATCHED_AT("last_matched_at"),
        MATCH_COUNT("match_count"),
        CREATED_AT("created_at"),
        UPDATED_AT("updated_at");

        private final String columnName;

        OrderColumn(String columnName) {
            this.columnName = columnName;
        }

        public String getColumnName() {
            return columnName;
        }
    }

    public long count(Filters filters, UUID organizationId, UUID tenantId) {
        FilterSqlFragment filterFragment = FilterSql.generate(filters, new RecognitionExclusionFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM assets_recognition_exclusions " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                filterFragment.whereSql())
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bindMap(filterFragment.bindings())
                        .mapTo(Long.class)
                        .one()
        );
    }

    public List<RecognitionExclusionEntry> findAll(Filters filters,
                                                   OrderColumn orderColumn,
                                                   OrderDirection orderDirection,
                                                   int limit,
                                                   int offset,
                                                   UUID organizationId,
                                                   UUID tenantId) {
        FilterSqlFragment filterFragment = FilterSql.generate(filters, new RecognitionExclusionFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM assets_recognition_exclusions " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                filterFragment.whereSql() +
                                "ORDER BY <order_column> <order_direction> NULLS LAST, name ASC " +
                                "LIMIT :limit OFFSET :offset")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bindMap(filterFragment.bindings())
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .define("order_column", orderColumn.getColumnName())
                        .define("order_direction", orderDirection)
                        .map(RecognitionExclusions::entry)
                        .list()
        );
    }

    public List<RecognitionExclusionEntry> findAllOfTenant(Handle handle, UUID organizationId, UUID tenantId,
                                                           boolean enabledOnly) {
        return handle.createQuery("SELECT * FROM assets_recognition_exclusions " +
                        "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                        (enabledOnly ? "AND enabled = true " : "") + "ORDER BY name ASC")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .map(RecognitionExclusions::entry)
                .list();
    }

    public Optional<RecognitionExclusionEntry> find(UUID uuid, UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM assets_recognition_exclusions WHERE uuid = :uuid " +
                                "AND organization_id = :organization_id AND tenant_id = :tenant_id")
                        .bind("uuid", uuid)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .map(RecognitionExclusions::entry)
                        .findOne()
        );
    }

    public RecognitionExclusionEntry create(UUID organizationId,
                                            UUID tenantId,
                                            String name,
                                            @Nullable String description,
                                            boolean enabled,
                                            Criteria criteria,
                                            @Nullable UUID createdByUserId,
                                            @Nullable String createdByName,
                                            @Nullable String createdByEmail) {
        Criteria c = criteria.normalized();

        RecognitionExclusionEntry created = nzyme.getDatabase().withHandle(handle ->
                bindCriteria(handle.createQuery("INSERT INTO assets_recognition_exclusions(uuid, organization_id, " +
                                "tenant_id, name, description, enabled, effect, mac, address_cidr, segment_uuid, " +
                                "definition_ids, category_ids, match_count, last_matched_at, created_by_user_id, " +
                                "created_by_name, created_by_email, created_at, updated_at) " +
                                "VALUES(:uuid, :organization_id, :tenant_id, :name, :description, :enabled, " +
                                ":effect, :mac, :address_cidr, :segment_uuid, :definition_ids::jsonb, " +
                                ":category_ids::jsonb, 0, NULL, :created_by_user_id, :created_by_name, " +
                                ":created_by_email, NOW(), NOW()) RETURNING *"), c)
                        .bind("uuid", UUID.randomUUID())
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("name", name)
                        .bind("description", description)
                        .bind("enabled", enabled)
                        .bind("created_by_user_id", createdByUserId)
                        .bind("created_by_name", createdByName)
                        .bind("created_by_email", createdByEmail)
                        .map(RecognitionExclusions::entry)
                        .one()
        );

        if (changesRecognition(created.enabled(), created.effect())) {
            recognition.markAllDue(organizationId, tenantId);
        }

        return created;
    }

    private static boolean changesRecognition(boolean enabled, String effect) {
        return enabled && RecognitionExclusionEffect.RECOGNITION.name().equals(effect);
    }

    public void update(RecognitionExclusionEntry existing, String name, @Nullable String description, boolean enabled,
                       Criteria criteria) {
        Criteria c = criteria.normalized();

        nzyme.getDatabase().useHandle(handle ->
                bindCriteria(handle.createUpdate("UPDATE assets_recognition_exclusions SET name = :name, " +
                                "description = :description, enabled = :enabled, effect = :effect, mac = :mac, " +
                                "address_cidr = :address_cidr, segment_uuid = :segment_uuid, " +
                                "definition_ids = :definition_ids::jsonb, category_ids = :category_ids::jsonb, " +
                                "updated_at = NOW() WHERE id = :id"), c)
                        .bind("id", existing.id())
                        .bind("name", name)
                        .bind("description", description)
                        .bind("enabled", enabled)
                        .execute()
        );

        if (changesRecognition(existing.enabled(), existing.effect()) || changesRecognition(enabled, c.effect())) {
            recognition.markAllDue(existing.organizationId(), existing.tenantId());
        }
    }

    public void setEnabled(RecognitionExclusionEntry existing, boolean enabled) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE assets_recognition_exclusions SET enabled = :enabled, " +
                                "updated_at = NOW() WHERE id = :id")
                        .bind("id", existing.id())
                        .bind("enabled", enabled)
                        .execute()
        );

        if (existing.enabled() != enabled && changesRecognition(true, existing.effect())) {
            recognition.markAllDue(existing.organizationId(), existing.tenantId());
        }
    }

    public void delete(RecognitionExclusionEntry existing) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("DELETE FROM assets_recognition_exclusions WHERE id = :id")
                        .bind("id", existing.id())
                        .execute()
        );

        if (changesRecognition(existing.enabled(), existing.effect())) {
            recognition.markAllDue(existing.organizationId(), existing.tenantId());
        }
    }

    public void recordMatches(Handle handle, Map<Long, Long> counts) {
        // In the order of the IDs: two nodes that count for the same exclusions lock them in the same order.
        for (Map.Entry<Long, Long> count : new TreeMap<>(counts).entrySet()) {
            handle.createUpdate("UPDATE assets_recognition_exclusions SET match_count = match_count + :count, " +
                            "last_matched_at = NOW() WHERE id = :id")
                    .bind("id", count.getKey())
                    .bind("count", count.getValue())
                    .execute();
        }
    }

    public Map<RecognitionExclusionEntry, RecognitionExclusionMatcher> compile(Handle handle,
                                                                               UUID organizationId,
                                                                               UUID tenantId,
                                                                               boolean enabledOnly) {
        Map<RecognitionExclusionEntry, RecognitionExclusionMatcher> result = new LinkedHashMap<>();
        for (RecognitionExclusionEntry entry : findAllOfTenant(handle, organizationId, tenantId, enabledOnly)) {
            try {
                result.put(entry, RecognitionExclusionMatcher.create(entry));
            } catch (IllegalArgumentException e) {
                LOG.error("Device recognition exclusion [{}] of tenant [{}/{}] has invalid criteria and is " +
                        "ignored: {}", entry.uuid(), organizationId, tenantId, e.getMessage());
            }
        }

        return result;
    }

    public Map<RecognitionExclusionEntry, RecognitionExclusionMatcher> compileAlertExclusions(Handle handle,
                                                                                             UUID organizationId,
                                                                                             UUID tenantId) {
        Map<RecognitionExclusionEntry, RecognitionExclusionMatcher> result = compile(handle, organizationId, tenantId, true);
        result.values().removeIf(matcher -> matcher.effect() != RecognitionExclusionEffect.ALERT);

        return result;
    }

    public static Optional<RecognitionExclusionEntry> covering(Map<RecognitionExclusionEntry, RecognitionExclusionMatcher> exclusions,
                                                               String definitionId,
                                                               String categoryId,
                                                               Collection<String> ancestorIds,
                                                               String mac,
                                                               DeviceRecognition.AssetNetwork network) {
        for (Map.Entry<RecognitionExclusionEntry, RecognitionExclusionMatcher> exclusion : exclusions.entrySet()) {
            if (exclusion.getValue().appliesTo(definitionId, categoryId, ancestorIds)
                    && exclusion.getValue().matchesAsset(mac, network.addresses(), network.segments())) {
                return Optional.of(exclusion.getKey());
            }
        }

        return Optional.empty();
    }

    public record MatchedAsset(UUID uuid, String mac) { }

    public record Impact(int matchingAssets, List<MatchedAsset> assets, boolean limited) {
        public static Impact empty() {
            return new Impact(0, Collections.emptyList(), false);
        }
    }

    public Impact calculateImpact(RecognitionExclusionMatcher matcher, UUID organizationId, UUID tenantId) {
        StringBuilder where = new StringBuilder("a.organization_id = :organization_id AND a.tenant_id = :tenant_id ");
        if (matcher.mac() != null) {
            where.append(matcher.macIsPrefix() ? "AND a.mac LIKE :mac_prefix " : "AND a.mac = :mac ");
        }
        if (matcher.cidr() != null) {
            where.append("AND EXISTS (SELECT 1 FROM assets_ip_addresses AS i WHERE i.asset_id = a.id " +
                    "AND i.address <<= :cidr::inet AND i.last_seen >= a.last_seen - interval '" +
                    DeviceRecognition.ADDRESS_MAX_AGE_DAYS + " days') ");
        }

        return nzyme.getDatabase().withHandle(handle -> {
            if (matcher.segment() != null) {
                return segmentImpact(handle, matcher, where.toString(), organizationId, tenantId);
            }

            long total = bindImpact(handle.createQuery("SELECT COUNT(*) FROM assets AS a WHERE " + where), matcher,
                    organizationId, tenantId)
                    .mapTo(Long.class)
                    .one();

            if (total == 0) {
                return Impact.empty();
            }

            List<MatchedAsset> sample = bindImpact(handle.createQuery("SELECT a.uuid, a.mac FROM assets AS a WHERE "
                            + where + "ORDER BY a.mac ASC LIMIT :limit"), matcher, organizationId, tenantId)
                    .bind("limit", IMPACT_SAMPLE_SIZE)
                    .map((rs, ctx) -> new MatchedAsset(UUID.fromString(rs.getString("uuid")), rs.getString("mac")))
                    .list();

            return new Impact((int) Math.min(total, Integer.MAX_VALUE), sample, false);
        });
    }

    private Impact segmentImpact(Handle handle, RecognitionExclusionMatcher matcher, String where,
                                 UUID organizationId, UUID tenantId) {
        List<MatchedAsset> candidates = bindImpact(handle.createQuery("SELECT a.uuid, a.mac FROM assets AS a WHERE "
                        + where + "ORDER BY a.last_seen DESC LIMIT :limit"), matcher, organizationId, tenantId)
                .bind("limit", IMPACT_MAX_CHECKED_ASSETS + 1)
                .map((rs, ctx) -> new MatchedAsset(UUID.fromString(rs.getString("uuid")), rs.getString("mac")))
                .list();

        boolean limited = candidates.size() > IMPACT_MAX_CHECKED_ASSETS;
        if (limited) {
            candidates = candidates.subList(0, IMPACT_MAX_CHECKED_ASSETS);
        }

        List<String> macs = new ArrayList<>();
        for (MatchedAsset candidate : candidates) {
            macs.add(candidate.mac());
        }

        Map<String, DeviceRecognition.AssetNetwork> networks = recognition.networksOf(handle, organizationId, tenantId, macs);

        List<MatchedAsset> matching = new ArrayList<>();
        for (MatchedAsset candidate : candidates) {
            DeviceRecognition.AssetNetwork network = networks.getOrDefault(candidate.mac(), DeviceRecognition.AssetNetwork.NONE);
            if (matcher.matchesAsset(candidate.mac(), network.addresses(), network.segments())) {
                matching.add(candidate);
            }
        }

        matching.sort(Comparator.comparing(MatchedAsset::mac));

        return new Impact(matching.size(),
                matching.size() > IMPACT_SAMPLE_SIZE ? List.copyOf(matching.subList(0, IMPACT_SAMPLE_SIZE)) : matching,
                limited);
    }

    private static Query bindImpact(Query query, RecognitionExclusionMatcher matcher, UUID organizationId, UUID tenantId) {
        query.bind("organization_id", organizationId).bind("tenant_id", tenantId);
        if (matcher.mac() != null) {
            query.bind("mac", matcher.mac()).bind("mac_prefix", matcher.mac() + ":%");
        }
        if (matcher.cidr() != null) {
            query.bind("cidr", matcher.cidr().toString());
        }

        return query;
    }

    private static <T extends org.jdbi.v3.core.statement.SqlStatement<T>> T bindCriteria(T statement, Criteria c) {
        return statement
                .bind("effect", c.effect())
                .bind("mac", c.mac())
                .bind("address_cidr", c.addressCidr())
                .bind("segment_uuid", c.segmentUuid())
                .bind("definition_ids", OM.writeValueAsString(c.definitionIds()))
                .bind("category_ids", OM.writeValueAsString(c.categoryIds()));
    }

    static RecognitionExclusionEntry entry(ResultSet rs, org.jdbi.v3.core.statement.StatementContext ctx)
            throws SQLException {
        return new RecognitionExclusionEntry(
                rs.getLong("id"),
                UUID.fromString(rs.getString("uuid")),
                UUID.fromString(rs.getString("organization_id")),
                UUID.fromString(rs.getString("tenant_id")),
                rs.getString("name"),
                rs.getString("description"),
                rs.getBoolean("enabled"),
                rs.getString("effect"),
                rs.getString("mac"),
                rs.getString("address_cidr"),
                rs.getString("segment_uuid") == null ? null : UUID.fromString(rs.getString("segment_uuid")),
                strings(rs.getString("definition_ids")),
                strings(rs.getString("category_ids")),
                rs.getLong("match_count"),
                rs.getTimestamp("last_matched_at") == null ? null : new DateTime(rs.getTimestamp("last_matched_at")),
                rs.getString("created_by_user_id") == null ? null : UUID.fromString(rs.getString("created_by_user_id")),
                rs.getString("created_by_name"),
                rs.getString("created_by_email"),
                new DateTime(rs.getTimestamp("created_at")),
                new DateTime(rs.getTimestamp("updated_at"))
        );
    }

    static List<String> strings(@Nullable String json) {
        if (json == null) {
            return List.of();
        }

        try {
            return OM.readValue(json, new TypeReference<List<String>>() { });
        } catch (Exception e) {
            return List.of();
        }
    }

}
