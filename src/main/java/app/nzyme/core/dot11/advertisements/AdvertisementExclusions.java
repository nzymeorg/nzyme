package app.nzyme.core.dot11.advertisements;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.Filters;
import com.google.common.collect.Maps;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.SqlStatement;
import org.joda.time.DateTime;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

public class AdvertisementExclusions {

    private static final Pattern BSSID = Pattern.compile("^([0-9A-F]{2}:){5}[0-9A-F]{2}$");
    private static final Pattern FINGERPRINT = Pattern.compile("^[0-9a-f]{64}$");

    private final NzymeNode nzyme;

    public AdvertisementExclusions(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public record Criteria(@Nullable String bssid, @Nullable String fingerprint) {

        public Criteria normalized() {
            String b = bssid == null || bssid.isBlank() ? null : bssid.trim().toUpperCase().replace("-", ":");
            String f = fingerprint == null || fingerprint.isBlank() ? null : fingerprint.trim().toLowerCase();

            if ((b == null) == (f == null)) {
                throw new IllegalArgumentException("An exclusion needs a BSSID or a fingerprint, and not both.");
            }

            if (b != null && !BSSID.matcher(b).matches()) {
                throw new IllegalArgumentException("BSSID [" + bssid.trim() + "] is not a valid MAC address.");
            }

            if (f != null && !FINGERPRINT.matcher(f).matches()) {
                throw new IllegalArgumentException("A fingerprint has 64 characters from 0 to 9 and a to f.");
            }

            return new Criteria(b, f);
        }

        public AdvertisementAnomalyType appliesTo() {
            return bssid != null ? AdvertisementAnomalyType.MULTIPLE_SSIDS : AdvertisementAnomalyType.BEACON_SWARM;
        }

    }

    public record Exclusion(long id,
                            UUID uuid,
                            String name,
                            @Nullable String description,
                            boolean enabled,
                            @Nullable String bssid,
                            @Nullable String fingerprint,
                            long matchCount,
                            @Nullable DateTime lastMatchedAt,
                            @Nullable String createdByName,
                            @Nullable String createdByEmail,
                            DateTime createdAt,
                            DateTime updatedAt) {

        public Criteria criteria() {
            return new Criteria(bssid, fingerprint);
        }

    }

    public record Enabled(Map<String, Long> bssids, Map<String, Long> fingerprints) {

        public static Enabled none() {
            return new Enabled(Map.of(), Map.of());
        }

    }

    public enum OrderColumn {

        NAME("name"),
        ENABLED("enabled"),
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
        FilterSqlFragment filterFragment = FilterSql.generate(filters, new AdvertisementExclusionFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM dot11_advertisement_exclusions " +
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
        FilterSqlFragment filterFragment = FilterSql.generate(filters, new AdvertisementExclusionFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM dot11_advertisement_exclusions " +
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
                handle.createQuery("SELECT * FROM dot11_advertisement_exclusions WHERE uuid = :uuid " +
                                "AND organization_id = :organization_id AND tenant_id = :tenant_id")
                        .bind("uuid", uuid)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .map((rs, ctx) -> exclusion(rs))
                        .findOne()
        );
    }

    public Map<String, Exclusion> findByValues(Collection<String> bssids,
                                               Collection<String> fingerprints,
                                               UUID organizationId,
                                               UUID tenantId) {
        Map<String, Exclusion> result = Maps.newHashMap();
        if (bssids.isEmpty() && fingerprints.isEmpty()) {
            return result;
        }

        nzyme.getDatabase().useHandle(handle ->
                handle.createQuery("SELECT * FROM dot11_advertisement_exclusions " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                "AND (bssid = ANY(CAST(:bssids AS text[])) " +
                                "OR fingerprint = ANY(CAST(:fingerprints AS text[]))) " +
                                "ORDER BY enabled ASC, id DESC")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("bssids", bssids.toArray(new String[0]))
                        .bind("fingerprints", fingerprints.toArray(new String[0]))
                        .map((rs, ctx) -> exclusion(rs))
                        .forEach(e -> result.put(e.bssid() != null ? e.bssid() : e.fingerprint(), e))
        );

        return result;
    }

    public boolean exists(Criteria criteria, UUID organizationId, UUID tenantId, @Nullable Long exceptId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT EXISTS (SELECT 1 FROM dot11_advertisement_exclusions " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                "AND (bssid = :bssid OR fingerprint = :fingerprint) " +
                                "AND id <> :except_id)")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("bssid", criteria.bssid() == null ? "" : criteria.bssid())
                        .bind("fingerprint", criteria.fingerprint() == null ? "" : criteria.fingerprint())
                        .bind("except_id", exceptId == null ? -1L : exceptId)
                        .mapTo(Boolean.class)
                        .one()
        );
    }

    public Exclusion create(UUID organizationId,
                            UUID tenantId,
                            String name,
                            @Nullable String description,
                            boolean enabled,
                            Criteria criteria,
                            @Nullable UUID createdByUserId,
                            @Nullable String createdByName,
                            @Nullable String createdByEmail) {
        Criteria c = criteria.normalized();

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("INSERT INTO dot11_advertisement_exclusions(uuid, organization_id, tenant_id, " +
                                "name, description, enabled, bssid, fingerprint, match_count, last_matched_at, " +
                                "created_by_user_id, created_by_name, created_by_email, created_at, updated_at) " +
                                "VALUES(:uuid, :organization_id, :tenant_id, :name, :description, :enabled, :bssid, " +
                                ":fingerprint, 0, NULL, :created_by_user_id, :created_by_name, :created_by_email, " +
                                "NOW(), NOW()) RETURNING *")
                        .bind("uuid", UUID.randomUUID())
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("name", name)
                        .bind("description", description)
                        .bind("enabled", enabled)
                        .bind("bssid", c.bssid())
                        .bind("fingerprint", c.fingerprint())
                        .bind("created_by_user_id", createdByUserId)
                        .bind("created_by_name", createdByName)
                        .bind("created_by_email", createdByEmail)
                        .map((rs, ctx) -> exclusion(rs))
                        .one()
        );
    }

    public void update(long id, String name, @Nullable String description, boolean enabled, Criteria criteria) {
        Criteria c = criteria.normalized();

        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE dot11_advertisement_exclusions SET name = :name, " +
                                "description = :description, enabled = :enabled, " +
                                "match_count = CASE WHEN bssid IS NOT DISTINCT FROM :bssid " +
                                "AND fingerprint IS NOT DISTINCT FROM :fingerprint THEN match_count ELSE 0 END, " +
                                "last_matched_at = CASE WHEN bssid IS NOT DISTINCT FROM :bssid " +
                                "AND fingerprint IS NOT DISTINCT FROM :fingerprint THEN last_matched_at END, " +
                                "bssid = :bssid, fingerprint = :fingerprint, updated_at = NOW() WHERE id = :id")
                        .bind("id", id)
                        .bind("name", name)
                        .bind("description", description)
                        .bind("enabled", enabled)
                        .bind("bssid", c.bssid())
                        .bind("fingerprint", c.fingerprint())
                        .execute()
        );
    }

    public void setEnabled(long id, boolean enabled) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE dot11_advertisement_exclusions SET enabled = :enabled, " +
                                "updated_at = NOW() WHERE id = :id")
                        .bind("id", id)
                        .bind("enabled", enabled)
                        .execute()
        );
    }

    public void delete(long id) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("DELETE FROM dot11_advertisement_exclusions WHERE id = :id")
                        .bind("id", id)
                        .execute()
        );
    }

    public Enabled findEnabled(Handle handle, UUID organizationId, UUID tenantId) {
        Map<String, Long> bssids = Maps.newHashMap();
        Map<String, Long> fingerprints = Maps.newHashMap();

        handle.createQuery("SELECT id, bssid, fingerprint FROM dot11_advertisement_exclusions " +
                        "WHERE organization_id = :organization_id AND tenant_id = :tenant_id AND enabled = true " +
                        "ORDER BY id DESC")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .map((rs, ctx) -> {
                    if (rs.getString("bssid") != null) {
                        bssids.put(rs.getString("bssid"), rs.getLong("id"));
                    } else {
                        fingerprints.put(rs.getString("fingerprint"), rs.getLong("id"));
                    }

                    return true;
                })
                .list();

        return new Enabled(bssids, fingerprints);
    }

    // Counts occasions, not runs: the detection meets what an exclusion leaves out every minute while it is on air.
    public void recordMatch(Handle handle, long id, DateTime at) {
        handle.createUpdate("UPDATE dot11_advertisement_exclusions SET " +
                        "match_count = match_count + CASE WHEN last_matched_at IS NULL " +
                        "OR :at > last_matched_at + :gap * INTERVAL '1 minute' THEN 1 ELSE 0 END, " +
                        "last_matched_at = GREATEST(last_matched_at, :at) WHERE id = :id")
                .bind("id", id)
                .bind("at", at)
                .bind("gap", AdvertisementAnomalyDetector.MERGE_GAP_MINUTES)
                .execute();
    }

    public long countMatchingAnomalies(Criteria criteria, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        Criteria c = criteria.normalized();

        return nzyme.getDatabase().withHandle(handle ->
                bindMatching(handle.createQuery("SELECT COUNT(*) FROM dot11_advertisement_anomalies AS anomaly " +
                        matchingSql(c)), c, taps)
                        .mapTo(Long.class)
                        .one()
        );
    }

    public int deleteMatchingAnomalies(Criteria criteria, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        Criteria c = criteria.normalized();

        return nzyme.getDatabase().withHandle(handle ->
                bindMatching(handle.createUpdate("DELETE FROM dot11_advertisement_anomalies AS anomaly " +
                        matchingSql(c)), c, taps)
                        .execute()
        );
    }

    private static String matchingSql(Criteria criteria) {
        String scope = "WHERE anomaly.tap_uuid IN (<taps>) AND anomaly.anomaly_type = :anomaly_type ";

        if (criteria.bssid() != null) {
            return scope + "AND anomaly.bssid = :bssid";
        }

        return scope + "AND EXISTS (SELECT 1 FROM dot11_advertisement_anomaly_ssids AS network " +
                "WHERE network.anomaly_id = anomaly.id AND network.fingerprint = :fingerprint)";
    }

    private static <T extends SqlStatement<T>> T bindMatching(T statement, Criteria criteria, List<UUID> taps) {
        statement.bindList("taps", taps).bind("anomaly_type", criteria.appliesTo().name());

        return criteria.bssid() != null
                ? statement.bind("bssid", criteria.bssid())
                : statement.bind("fingerprint", criteria.fingerprint());
    }

    private static Exclusion exclusion(ResultSet rs) throws SQLException {
        Timestamp lastMatchedAt = rs.getTimestamp("last_matched_at");

        return new Exclusion(
                rs.getLong("id"),
                UUID.fromString(rs.getString("uuid")),
                rs.getString("name"),
                rs.getString("description"),
                rs.getBoolean("enabled"),
                rs.getString("bssid"),
                rs.getString("fingerprint"),
                rs.getLong("match_count"),
                lastMatchedAt == null ? null : new DateTime(lastMatchedAt),
                rs.getString("created_by_name"),
                rs.getString("created_by_email"),
                new DateTime(rs.getTimestamp("created_at")),
                new DateTime(rs.getTimestamp("updated_at"))
        );
    }

}
