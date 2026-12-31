package app.nzyme.core.dot11.bandits;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.Filters;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.SqlStatement;
import org.joda.time.DateTime;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class DeviceRecognitionExclusions {

    public static final int MAX_NAME_LENGTH = 255;
    public static final int MAX_DESCRIPTION_LENGTH = 2000;

    public static final int MAX_EXCLUSIONS = 5000;

    private static final String DUPLICATE = "There is an exclusion for this already.";

    private final NzymeNode nzyme;

    public DeviceRecognitionExclusions(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public record Criteria(@Nullable String definitionId, @Nullable String bssid) {

        public Criteria normalized() {
            String d = definitionId == null || definitionId.isBlank() ? null : definitionId.trim();
            String b = bssid == null || bssid.isBlank() ? null : bssid.trim().toUpperCase().replace("-", ":");

            if (d == null && b == null) {
                throw new IllegalArgumentException("An exclusion needs a device definition or a BSSID.");
            }

            if (d != null && !BanditDefinitions.ID.matcher(d).matches()) {
                throw new IllegalArgumentException("The ID of the device definition is not valid.");
            }

            if (b != null && !BanditExclusions.BSSID.matcher(b).matches()) {
                throw new IllegalArgumentException("The BSSID is not a valid MAC address.");
            }

            return new Criteria(d, b);
        }

    }

    public record Exclusion(long id,
                            UUID uuid,
                            String name,
                            @Nullable String description,
                            boolean enabled,
                            @Nullable String definitionId,
                            @Nullable String definitionName,
                            @Nullable String bssid,
                            long matchCount,
                            @Nullable DateTime lastMatchedAt,
                            @Nullable String createdByName,
                            @Nullable String createdByEmail,
                            DateTime createdAt,
                            DateTime updatedAt) {

        public Criteria criteria() {
            return new Criteria(definitionId, bssid);
        }

    }

    public record Enabled(Map<String, Long> exclusions, String signature) {

        public Optional<Long> covering(String definitionId, String bssid) {
            if (exclusions.isEmpty()) {
                return Optional.empty();
            }

            String b = bssid.toUpperCase();
            Long id = exclusions.get(key(definitionId, b));
            if (id == null) {
                id = exclusions.get(key(null, b));
            }
            if (id == null) {
                id = exclusions.get(key(definitionId, null));
            }

            return Optional.ofNullable(id);
        }

        private static String key(@Nullable String definitionId, @Nullable String bssid) {
            return (bssid == null ? "" : bssid) + "|" + (definitionId == null ? "" : definitionId);
        }

    }

    public enum OrderColumn {

        NAME("name"),
        ENABLED("enabled"),
        DEFINITION("definition_name"),
        BSSID("bssid"),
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
        FilterSqlFragment filterFragment = FilterSql.generate(filters, new DeviceRecognitionExclusionFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM dot11_device_recognition_exclusions " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                filterFragment.whereSql())
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bindMap(filterFragment.bindings())
                        .mapTo(Long.class)
                        .one()
        );
    }

    public List<Exclusion> findAll(Filters filters,
                                   OrderColumn orderColumn,
                                   OrderDirection orderDirection,
                                   int limit,
                                   int offset,
                                   UUID organizationId,
                                   UUID tenantId) {
        FilterSqlFragment filterFragment = FilterSql.generate(filters, new DeviceRecognitionExclusionFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM dot11_device_recognition_exclusions " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                filterFragment.whereSql() +
                                "ORDER BY <order_column> <order_direction> NULLS LAST, name ASC, id ASC " +
                                "LIMIT :limit OFFSET :offset")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bindMap(filterFragment.bindings())
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .define("order_column", orderColumn.getColumnName())
                        .define("order_direction", orderDirection)
                        .map((rs, ctx) -> exclusion(rs))
                        .list()
        );
    }

    public Optional<Exclusion> find(UUID uuid, UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM dot11_device_recognition_exclusions WHERE uuid = :uuid " +
                                "AND organization_id = :organization_id AND tenant_id = :tenant_id")
                        .bind("uuid", uuid)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .map((rs, ctx) -> exclusion(rs))
                        .findOne()
        );
    }

    public Optional<Exclusion> findByCriteria(Criteria criteria,
                                              UUID organizationId,
                                              UUID tenantId,
                                              @Nullable UUID except) {
        Criteria c = criteria.normalized();

        return nzyme.getDatabase().withHandle(handle -> findByCriteria(handle, c, organizationId, tenantId, except));
    }

    private static Optional<Exclusion> findByCriteria(Handle handle,
                                                      Criteria normalized,
                                                      UUID organizationId,
                                                      UUID tenantId,
                                                      @Nullable UUID except) {
        return handle.createQuery("SELECT * FROM dot11_device_recognition_exclusions " +
                        "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                        "AND definition_id IS NOT DISTINCT FROM :definition_id " +
                        "AND bssid IS NOT DISTINCT FROM :bssid " +
                        "AND uuid IS DISTINCT FROM :except ORDER BY enabled DESC, id DESC LIMIT 1")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bindByType("definition_id", normalized.definitionId(), String.class)
                .bindByType("bssid", normalized.bssid(), String.class)
                .bindByType("except", except, UUID.class)
                .map((rs, ctx) -> exclusion(rs))
                .findOne();
    }

    public Exclusion create(UUID organizationId,
                            UUID tenantId,
                            String name,
                            @Nullable String description,
                            boolean enabled,
                            Criteria criteria,
                            @Nullable String definitionName,
                            @Nullable UUID createdByUserId,
                            @Nullable String createdByName,
                            @Nullable String createdByEmail) {
        Criteria c = criteria.normalized();

        return nzyme.getDatabase().inTransaction(handle -> {
            Bandits.lock(handle, "dot11_device_recognition_exclusions|" + tenantId);

            if (findByCriteria(handle, c, organizationId, tenantId, null).isPresent()) {
                throw new IllegalArgumentException(DUPLICATE);
            }

            long existing = handle.createQuery("SELECT COUNT(*) FROM dot11_device_recognition_exclusions " +
                            "WHERE organization_id = :organization_id AND tenant_id = :tenant_id")
                    .bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .mapTo(Long.class)
                    .one();
            if (existing >= MAX_EXCLUSIONS) {
                throw new IllegalArgumentException("There cannot be more than " + MAX_EXCLUSIONS + " exclusions.");
            }

            return handle.createQuery("INSERT INTO dot11_device_recognition_exclusions(uuid, organization_id, " +
                                "tenant_id, name, description, enabled, definition_id, definition_name, bssid, " +
                                "match_count, last_matched_at, created_by_user_id, created_by_name, " +
                                "created_by_email, created_at, updated_at) VALUES(:uuid, :organization_id, " +
                                ":tenant_id, :name, :description, :enabled, :definition_id, :definition_name, " +
                                ":bssid, 0, NULL, :created_by_user_id, :created_by_name, :created_by_email, " +
                                "NOW(), NOW()) RETURNING *")
                        .bind("uuid", UUID.randomUUID())
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("name", name)
                        .bind("description", description)
                        .bind("enabled", enabled)
                        .bind("definition_id", c.definitionId())
                        .bind("definition_name", c.definitionId() == null ? null : definitionName)
                        .bind("bssid", c.bssid())
                        .bind("created_by_user_id", createdByUserId)
                        .bind("created_by_name", createdByName)
                        .bind("created_by_email", createdByEmail)
                        .map((rs, ctx) -> exclusion(rs))
                        .one();
        });
    }

    public void update(Exclusion exclusion,
                       UUID organizationId,
                       UUID tenantId,
                       String name,
                       @Nullable String description,
                       boolean enabled,
                       Criteria criteria,
                       @Nullable String definitionName) {
        Criteria c = criteria.normalized();

        nzyme.getDatabase().useTransaction(handle -> {
            Bandits.lock(handle, "dot11_device_recognition_exclusions|" + tenantId);

            if (findByCriteria(handle, c, organizationId, tenantId, exclusion.uuid()).isPresent()) {
                throw new IllegalArgumentException(DUPLICATE);
            }

            handle.createUpdate("UPDATE dot11_device_recognition_exclusions SET name = :name, " +
                                "description = :description, enabled = :enabled, " +
                                "match_count = CASE WHEN definition_id IS NOT DISTINCT FROM :definition_id " +
                                "AND bssid IS NOT DISTINCT FROM :bssid THEN match_count ELSE 0 END, " +
                                "last_matched_at = CASE WHEN definition_id IS NOT DISTINCT FROM :definition_id " +
                                "AND bssid IS NOT DISTINCT FROM :bssid THEN last_matched_at END, " +
                                "definition_id = :definition_id, definition_name = :definition_name, " +
                                "bssid = :bssid, updated_at = NOW() WHERE id = :id")
                        .bind("id", exclusion.id())
                        .bind("name", name)
                        .bind("description", description)
                        .bind("enabled", enabled)
                        .bindByType("definition_id", c.definitionId(), String.class)
                        .bind("definition_name", c.definitionId() == null ? null : definitionName)
                        .bindByType("bssid", c.bssid(), String.class)
                        .execute();
        });
    }

    void definitionsLoaded(BanditDefinitions definitions) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE dot11_device_recognition_exclusions AS e SET definition_name = d.name " +
                                "FROM " + DeviceRecognitions.DEFINITIONS_ROWS + " WHERE e.definition_id = d.id " +
                                "AND e.definition_name IS DISTINCT FROM d.name")
                        .bind(DeviceRecognitions.DEFINITIONS_BINDING,
                                DeviceRecognitions.definitionRows(definitions.definitions()))
                        .execute()
        );
    }

    public void setEnabled(long id, boolean enabled) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE dot11_device_recognition_exclusions SET enabled = :enabled, " +
                                "updated_at = NOW() WHERE id = :id")
                        .bind("id", id)
                        .bind("enabled", enabled)
                        .execute()
        );
    }

    public void delete(long id) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("DELETE FROM dot11_device_recognition_exclusions WHERE id = :id")
                        .bind("id", id)
                        .execute()
        );
    }

    Enabled findEnabled(UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle -> findEnabled(handle, organizationId, tenantId));
    }

    Enabled findEnabled(Handle handle, UUID organizationId, UUID tenantId) {
        // Read first: an exclusion that is written in between is then loaded with the next report.
        String signature = signature(handle, organizationId, tenantId);

        Map<String, Long> exclusions = new HashMap<>();
        handle.createQuery("SELECT id, definition_id, bssid FROM dot11_device_recognition_exclusions " +
                        "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                        "AND enabled = true ORDER BY id DESC LIMIT :limit")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("limit", MAX_EXCLUSIONS)
                .map((rs, ctx) -> exclusions.putIfAbsent(
                        Enabled.key(rs.getString("definition_id"), rs.getString("bssid")), rs.getLong("id")))
                .list();

        return new Enabled(exclusions, signature);
    }

    String signature(Handle handle, UUID organizationId, UUID tenantId) {
        return handle.createQuery("SELECT COUNT(*) || '|' || COALESCE(MAX(updated_at)::text, '') " +
                        "FROM dot11_device_recognition_exclusions " +
                        "WHERE organization_id = :organization_id AND tenant_id = :tenant_id")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .mapTo(String.class)
                .one();
    }

    void recordMatch(long id, DateTime at) {
        BanditExclusions.recordMatch(nzyme, "dot11_device_recognition_exclusions", id, at);
    }

    public long countMatchingRecognitions(Criteria criteria, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        Criteria c = criteria.normalized();

        return nzyme.getDatabase().withHandle(handle ->
                bindMatching(handle.createQuery("SELECT COUNT(*) FROM dot11_device_recognitions AS r " +
                        matchingSql(c)), c, taps)
                        .mapTo(Long.class)
                        .one()
        );
    }

    public int deleteMatchingRecognitions(Criteria criteria, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        Criteria c = criteria.normalized();

        return nzyme.getDatabase().withHandle(handle ->
                bindMatching(handle.createUpdate("DELETE FROM dot11_device_recognitions AS r " +
                        matchingSql(c)), c, taps)
                        .execute()
        );
    }

    private static String matchingSql(Criteria criteria) {
        return "WHERE r.tap_uuid IN (<taps>)"
                + (criteria.bssid() == null ? "" : " AND r.bssid = :bssid")
                + (criteria.definitionId() == null ? "" : " AND r.definition_id = :definition_id");
    }

    private static <T extends SqlStatement<T>> T bindMatching(T statement, Criteria criteria, List<UUID> taps) {
        statement.bindList("taps", taps);

        if (criteria.bssid() != null) {
            statement.bind("bssid", criteria.bssid());
        }

        if (criteria.definitionId() != null) {
            statement.bind("definition_id", criteria.definitionId());
        }

        return statement;
    }

    private static Exclusion exclusion(ResultSet rs) throws SQLException {
        Timestamp lastMatchedAt = rs.getTimestamp("last_matched_at");

        return new Exclusion(
                rs.getLong("id"),
                UUID.fromString(rs.getString("uuid")),
                rs.getString("name"),
                rs.getString("description"),
                rs.getBoolean("enabled"),
                rs.getString("definition_id"),
                rs.getString("definition_name"),
                rs.getString("bssid"),
                rs.getLong("match_count"),
                lastMatchedAt == null ? null : new DateTime(lastMatchedAt),
                rs.getString("created_by_name"),
                rs.getString("created_by_email"),
                new DateTime(rs.getTimestamp("created_at")),
                new DateTime(rs.getTimestamp("updated_at"))
        );
    }

}
