package app.nzyme.core.dot11.bandits;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.util.Tools;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.Filters;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

public class BanditExclusions {

    public static final int MAX_NAME_LENGTH = 255;
    public static final int MAX_DESCRIPTION_LENGTH = 2000;

    public static final int MAX_EXCLUSIONS = 5000;

    public static final int MAX_ENABLED = MAX_EXCLUSIONS;

    static final int OCCASION_GAP_MINUTES = 15;

    static final Pattern BSSID = Pattern.compile("^([0-9A-F]{2}:){5}[0-9A-F]{2}$");
    private static final Pattern FINGERPRINT = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern CONNECT_ID = Pattern.compile("^[a-z0-9][a-z0-9._-]{0,63}$");

    private final NzymeNode nzyme;

    public BanditExclusions(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public record Criteria(@Nullable BanditSource banditSource,
                           @Nullable String banditId,
                           @Nullable String bssid,
                           @Nullable String ssid,
                           @Nullable String fingerprint,
                           @Nullable String deviceId) {

        public Criteria normalized() {
            String id = banditId == null || banditId.isBlank() ? null : banditId.trim();
            String b = bssid == null || bssid.isBlank() ? null : bssid.trim().toUpperCase().replace("-", ":");
            String s = ssid == null ? null : Tools.sanitizeSSID(ssid);
            String f = fingerprint == null || fingerprint.isBlank() ? null : fingerprint.trim().toLowerCase();

            String d = deviceId == null ? null : Tools.sanitizeSSID(deviceId);

            if (s != null && s.isEmpty()) {
                s = null;
            }

            if (d != null && d.isEmpty()) {
                d = null;
            }

            if ((id == null) != (banditSource == null)) {
                throw new IllegalArgumentException("A bandit is named by its source and its ID.");
            }

            if (id == null && b == null && s == null && f == null && d == null) {
                throw new IllegalArgumentException(
                        "An exclusion needs a bandit, a BSSID, an SSID, a fingerprint or a device ID.");
            }

            if (id != null) {
                boolean valid = banditSource == BanditSource.CONNECT ? CONNECT_ID.matcher(id).matches() : isUuid(id);
                if (!valid) {
                    throw new IllegalArgumentException("The ID of the bandit is not valid.");
                }
            }

            if (b != null && !BSSID.matcher(b).matches()) {
                throw new IllegalArgumentException("The BSSID is not a valid MAC address.");
            }

            if (s != null && s.length() > BanditRules.MAX_STRING_LENGTH) {
                throw new IllegalArgumentException("The SSID is longer than " + BanditRules.MAX_STRING_LENGTH
                        + " characters.");
            }

            if (f != null && !FINGERPRINT.matcher(f).matches()) {
                throw new IllegalArgumentException("A fingerprint has 64 characters from 0 to 9 and a to f.");
            }

            if (d != null && d.getBytes(StandardCharsets.UTF_8).length > BanditScan.MAX_DEVICE_ID_LENGTH) {
                throw new IllegalArgumentException("The device ID is longer than " + BanditScan.MAX_DEVICE_ID_LENGTH
                        + " bytes.");
            }

            return new Criteria(id == null ? null : banditSource, id, b, s, f, d);
        }

        public boolean covers(BanditDefinition bandit, BanditObservation observation) {
            return (banditId == null || (bandit.source() == banditSource && bandit.id().equals(banditId)))
                    && (bssid == null || bssid.equalsIgnoreCase(observation.bssid()))
                    && (ssid == null || observation.ssids().contains(ssid))
                    && (fingerprint == null || observation.fingerprintsHigh().contains(fingerprint)
                            || observation.fingerprintsMedium().contains(fingerprint)
                            || observation.fingerprintsLow().contains(fingerprint))
                    && (deviceId == null || deviceId.equalsIgnoreCase(observation.deviceId()));
        }

        boolean names(BanditDetections.Detection detection) {
            return (banditId == null
                    || (detection.banditSource() == banditSource && detection.banditId().equals(banditId)))
                    && (bssid == null || bssid.equalsIgnoreCase(detection.bssid()))
                    && (deviceId == null || deviceId.equalsIgnoreCase(detection.deviceId()));
        }

        boolean covers(BanditDetections.Stored stored) {
            return (ssid == null || stored.ssids().contains(ssid))
                    && (fingerprint == null || stored.fingerprints().contains(fingerprint));
        }

        private static boolean isUuid(String id) {
            try {
                return UUID.fromString(id).toString().equals(id.toLowerCase());
            } catch (IllegalArgumentException e) {
                return false;
            }
        }

    }

    public record Exclusion(long id,
                            UUID uuid,
                            String name,
                            @Nullable String description,
                            boolean enabled,
                            @Nullable BanditSource banditSource,
                            @Nullable String banditId,
                            @Nullable String banditName,
                            @Nullable String bssid,
                            @Nullable String ssid,
                            @Nullable String fingerprint,
                            @Nullable String deviceId,
                            long matchCount,
                            @Nullable DateTime lastMatchedAt,
                            @Nullable String createdByName,
                            @Nullable String createdByEmail,
                            DateTime createdAt,
                            DateTime updatedAt) {

        public Criteria criteria() {
            return new Criteria(banditSource, banditId, bssid, ssid, fingerprint, deviceId);
        }

        // Every node applies a changed exclusion within the time it keeps the state of a tenant.
        public DateTime appliedBy() {
            return updatedAt.plusSeconds(2 * Bandits.TENANT_STATE_SECONDS);
        }

    }

    public enum OrderColumn {

        NAME("name"),
        ENABLED("enabled"),
        BANDIT_NAME("bandit_name"),
        BSSID("bssid"),
        SSID("ssid"),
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
        FilterSqlFragment filterFragment = FilterSql.generate(filters, new BanditExclusionFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM dot11_bandit_exclusions " +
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
        FilterSqlFragment filterFragment = FilterSql.generate(filters, new BanditExclusionFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM dot11_bandit_exclusions " +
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
                handle.createQuery("SELECT * FROM dot11_bandit_exclusions WHERE uuid = :uuid " +
                                "AND organization_id = :organization_id AND tenant_id = :tenant_id")
                        .bind("uuid", uuid)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .map((rs, ctx) -> exclusion(rs))
                        .findOne()
        );
    }

    public boolean exists(Criteria criteria, UUID organizationId, UUID tenantId, @Nullable Long exceptId) {
        Criteria c = criteria.normalized();

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT EXISTS (SELECT 1 FROM dot11_bandit_exclusions " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                "AND bandit_source IS NOT DISTINCT FROM :bandit_source " +
                                "AND bandit_id IS NOT DISTINCT FROM :bandit_id " +
                                "AND bssid IS NOT DISTINCT FROM :bssid AND ssid IS NOT DISTINCT FROM :ssid " +
                                "AND fingerprint IS NOT DISTINCT FROM :fingerprint " +
                                "AND device_id IS NOT DISTINCT FROM :device_id AND id <> :except_id)")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("bandit_source", c.banditSource() == null ? null : c.banditSource().name())
                        .bind("bandit_id", c.banditId())
                        .bind("bssid", c.bssid())
                        .bind("ssid", c.ssid())
                        .bind("fingerprint", c.fingerprint())
                        .bind("device_id", c.deviceId())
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
                            @Nullable String banditName,
                            @Nullable UUID createdByUserId,
                            @Nullable String createdByName,
                            @Nullable String createdByEmail) {
        Criteria c = criteria.normalized();

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("INSERT INTO dot11_bandit_exclusions(uuid, organization_id, tenant_id, name, " +
                                "description, enabled, bandit_source, bandit_id, bandit_name, bssid, ssid, " +
                                "fingerprint, device_id, match_count, last_matched_at, created_by_user_id, " +
                                "created_by_name, " +
                                "created_by_email, created_at, updated_at) VALUES(:uuid, :organization_id, " +
                                ":tenant_id, :name, :description, :enabled, :bandit_source, :bandit_id, " +
                                ":bandit_name, :bssid, :ssid, :fingerprint, :device_id, 0, NULL, " +
                                ":created_by_user_id, " +
                                ":created_by_name, :created_by_email, NOW(), NOW()) RETURNING *")
                        .bind("uuid", UUID.randomUUID())
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("name", name)
                        .bind("description", description)
                        .bind("enabled", enabled)
                        .bind("bandit_source", c.banditSource() == null ? null : c.banditSource().name())
                        .bind("bandit_id", c.banditId())
                        .bind("bandit_name", c.banditId() == null ? null : banditName)
                        .bind("bssid", c.bssid())
                        .bind("ssid", c.ssid())
                        .bind("fingerprint", c.fingerprint())
                        .bind("device_id", c.deviceId())
                        .bind("created_by_user_id", createdByUserId)
                        .bind("created_by_name", createdByName)
                        .bind("created_by_email", createdByEmail)
                        .map((rs, ctx) -> exclusion(rs))
                        .one()
        );
    }

    public void update(long id,
                       String name,
                       @Nullable String description,
                       boolean enabled,
                       Criteria criteria,
                       @Nullable String banditName) {
        Criteria c = criteria.normalized();
        String same = "bandit_source IS NOT DISTINCT FROM :bandit_source AND bandit_id IS NOT DISTINCT FROM " +
                ":bandit_id AND bssid IS NOT DISTINCT FROM :bssid AND ssid IS NOT DISTINCT FROM :ssid " +
                "AND fingerprint IS NOT DISTINCT FROM :fingerprint AND device_id IS NOT DISTINCT FROM :device_id";

        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE dot11_bandit_exclusions SET name = :name, description = :description, " +
                                "enabled = :enabled, " +
                                "match_count = CASE WHEN " + same + " THEN match_count ELSE 0 END, " +
                                "last_matched_at = CASE WHEN " + same + " THEN last_matched_at END, " +
                                "bandit_source = :bandit_source, bandit_id = :bandit_id, " +
                                "bandit_name = :bandit_name, bssid = :bssid, ssid = :ssid, " +
                                "fingerprint = :fingerprint, device_id = :device_id, updated_at = NOW() " +
                                "WHERE id = :id")
                        .bind("id", id)
                        .bind("name", name)
                        .bind("description", description)
                        .bind("enabled", enabled)
                        .bind("bandit_source", c.banditSource() == null ? null : c.banditSource().name())
                        .bind("bandit_id", c.banditId())
                        .bind("bandit_name", c.banditId() == null ? null : banditName)
                        .bind("bssid", c.bssid())
                        .bind("ssid", c.ssid())
                        .bind("fingerprint", c.fingerprint())
                        .bind("device_id", c.deviceId())
                        .execute()
        );
    }

    public void setEnabled(long id, boolean enabled) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE dot11_bandit_exclusions SET enabled = :enabled, " +
                                "updated_at = NOW() WHERE id = :id")
                        .bind("id", id)
                        .bind("enabled", enabled)
                        .execute()
        );
    }

    public void delete(long id) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("DELETE FROM dot11_bandit_exclusions WHERE id = :id")
                        .bind("id", id)
                        .execute()
        );
    }

    public boolean isFull(UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM dot11_bandit_exclusions " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .mapTo(Long.class)
                        .one()
        ) >= MAX_EXCLUSIONS;
    }

    List<Exclusion> findEnabled(UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM dot11_bandit_exclusions " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                "AND enabled = true ORDER BY id DESC LIMIT :limit")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("limit", MAX_ENABLED)
                        .map((rs, ctx) -> exclusion(rs))
                        .list()
        );
    }

    void recordMatch(long id, DateTime at) {
        recordMatch(nzyme, "dot11_bandit_exclusions", id, at);
    }

    // Counts occasions, not reports: what is excluded is in every report of every tap while it is on air.
    static void recordMatch(NzymeNode nzyme, String table, long id, DateTime at) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE <table> SET " +
                                "match_count = match_count + CASE WHEN last_matched_at IS NULL " +
                                "OR :at > last_matched_at + :gap * INTERVAL '1 minute' THEN 1 ELSE 0 END, " +
                                "last_matched_at = GREATEST(last_matched_at, :at) WHERE id = :id " +
                                "AND (last_matched_at IS NULL OR :at > last_matched_at + INTERVAL '1 minute')")
                        .define("table", table)
                        .bind("id", id)
                        .bind("at", at)
                        .bind("gap", OCCASION_GAP_MINUTES)
                        .execute()
        );
    }

    private static Exclusion exclusion(ResultSet rs) throws SQLException {
        Timestamp lastMatchedAt = rs.getTimestamp("last_matched_at");
        return new Exclusion(
                rs.getLong("id"),
                UUID.fromString(rs.getString("uuid")),
                rs.getString("name"),
                rs.getString("description"),
                rs.getBoolean("enabled"),
                BanditSource.ofName(rs.getString("bandit_source")).orElse(null),
                rs.getString("bandit_id"),
                rs.getString("bandit_name"),
                rs.getString("bssid"),
                rs.getString("ssid"),
                rs.getString("fingerprint"),
                rs.getString("device_id"),
                rs.getLong("match_count"),
                lastMatchedAt == null ? null : new DateTime(lastMatchedAt),
                rs.getString("created_by_name"),
                rs.getString("created_by_email"),
                new DateTime(rs.getTimestamp("created_at")),
                new DateTime(rs.getTimestamp("updated_at"))
        );
    }

}
