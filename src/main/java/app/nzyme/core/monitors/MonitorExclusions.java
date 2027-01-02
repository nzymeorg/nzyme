package app.nzyme.core.monitors;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.monitors.db.MonitorEntry;
import app.nzyme.core.util.filters.FilterGroup;
import app.nzyme.core.util.filters.FilterNode;
import app.nzyme.core.util.filters.FilterParser;
import app.nzyme.core.util.filters.FilterScope;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.FilterValueCheck;
import app.nzyme.core.util.filters.Filters;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.Handle;
import org.joda.time.DateTime;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public class MonitorExclusions {

    public static final int MAX_PER_MONITOR = 50;
    public static final int MAX_NAME_LENGTH = 255;
    public static final int MAX_DESCRIPTION_LENGTH = 2000;
    public static final int MAX_FILTERS_LENGTH = 20_000;

    public record Exclusion(UUID uuid,
                            long monitorId,
                            UUID organizationId,
                            UUID tenantId,
                            String name,
                            @Nullable String description,
                            boolean enabled,
                            String filters,
                            @Nullable String createdByName,
                            DateTime createdAt,
                            DateTime updatedAt) { }

    private final NzymeNode nzyme;

    public MonitorExclusions(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public List<Exclusion> findAllOfMonitor(long monitorId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM monitor_exclusions WHERE monitor_id = :monitor_id " +
                                "ORDER BY name ASC, id ASC LIMIT :limit")
                        .bind("monitor_id", monitorId)
                        .bind("limit", MAX_PER_MONITOR)
                        .map((rs, ctx) -> map(rs))
                        .list()
        );
    }

    public Optional<Exclusion> find(UUID uuid, UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM monitor_exclusions WHERE uuid = :uuid " +
                                "AND organization_id = :organization_id AND tenant_id = :tenant_id")
                        .bind("uuid", uuid)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .map((rs, ctx) -> map(rs))
                        .findOne()
        );
    }

    public static class MonitorNotFoundException extends RuntimeException { }

    // Throws IllegalArgumentException with a reason a user can read.
    public Exclusion create(MonitorEntry monitor,
                            String name,
                            @Nullable String description,
                            boolean enabled,
                            String filters,
                            @Nullable UUID userId,
                            @Nullable String userName,
                            @Nullable String userEmail) {
        return nzyme.getDatabase().inTransaction(handle -> {
            List<Exclusion> existing = lockAndFind(handle, monitor.id());

            // Locked, so that a monitor that is deleted meanwhile is not found here and not an error of the insert.
            if (handle.createQuery("SELECT id FROM monitors WHERE id = :id FOR KEY SHARE")
                    .bind("id", monitor.id())
                    .mapTo(Long.class)
                    .findOne()
                    .isEmpty()) {
                throw new MonitorNotFoundException();
            }

            if (existing.size() >= MAX_PER_MONITOR) {
                throw new IllegalArgumentException("A monitor cannot have more than " + MAX_PER_MONITOR
                        + " exclusions.");
            }

            String stored = validated(monitor, filters, enabled ? existing : List.of(), null, null);

            return handle.createQuery("INSERT INTO monitor_exclusions(uuid, monitor_id, organization_id, " +
                            "tenant_id, name, description, enabled, filters, created_by_user_id, " +
                            "created_by_name, created_by_email, created_at, updated_at) VALUES(:uuid, " +
                            ":monitor_id, :organization_id, :tenant_id, :name, :description, :enabled, " +
                            ":filters::jsonb, :user_id, :user_name, :user_email, NOW(), NOW()) RETURNING *")
                    .bind("uuid", UUID.randomUUID())
                    .bind("monitor_id", monitor.id())
                    .bind("organization_id", monitor.organizationId())
                    .bind("tenant_id", monitor.tenantId())
                    .bind("name", name)
                    .bind("description", description)
                    .bind("enabled", enabled)
                    .bind("filters", stored)
                    .bindByType("user_id", userId, UUID.class)
                    .bind("user_name", userName)
                    .bind("user_email", userEmail)
                    .map((rs, ctx) -> map(rs))
                    .one();
        });
    }

    public Optional<Exclusion> update(MonitorEntry monitor,
                                      UUID uuid,
                                      String name,
                                      @Nullable String description,
                                      String filters) {
        return nzyme.getDatabase().inTransaction(handle -> {
            List<Exclusion> existing = lockAndFind(handle, monitor.id());
            Optional<Exclusion> current = existing.stream().filter(e -> e.uuid().equals(uuid)).findFirst();
            if (current.isEmpty()) {
                return Optional.empty();
            }

            String stored = validated(monitor, filters,
                    current.get().enabled() ? existing : List.of(), uuid, current.get().filters());

            return handle.createQuery("UPDATE monitor_exclusions SET name = :name, description = :description, " +
                            "filters = :filters::jsonb, updated_at = NOW() WHERE uuid = :uuid RETURNING *")
                    .bind("uuid", uuid)
                    .bind("name", name)
                    .bind("description", description)
                    .bind("filters", stored)
                    .map((rs, ctx) -> map(rs))
                    .findOne();
        });
    }

    public Optional<Exclusion> setEnabled(MonitorEntry monitor, UUID uuid, boolean enabled) {
        return nzyme.getDatabase().inTransaction(handle -> {
            List<Exclusion> existing = lockAndFind(handle, monitor.id());
            Optional<Exclusion> current = existing.stream().filter(e -> e.uuid().equals(uuid)).findFirst();
            if (current.isEmpty()) {
                return Optional.empty();
            }

            if (enabled && !current.get().enabled()) {
                validated(monitor, current.get().filters(), existing, uuid, null);
            }

            return handle.createQuery("UPDATE monitor_exclusions SET enabled = :enabled, updated_at = NOW() " +
                            "WHERE uuid = :uuid RETURNING *")
                    .bind("uuid", uuid)
                    .bind("enabled", enabled)
                    .map((rs, ctx) -> map(rs))
                    .findOne();
        });
    }

    public boolean delete(UUID uuid, UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createUpdate("DELETE FROM monitor_exclusions WHERE uuid = :uuid " +
                                "AND organization_id = :organization_id AND tenant_id = :tenant_id")
                        .bind("uuid", uuid)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .execute() > 0
        );
    }

    public Filters effectiveFilters(MonitorEntry monitor) {
        return effectiveFilters(monitor, findAllOfMonitor(monitor.id()));
    }

    public static Filters effectiveFilters(MonitorEntry monitor, List<Exclusion> exclusions) {
        FilterScope scope = FilterScope.tenant(monitor.organizationId(), monitor.tenantId());
        Filters own = FilterParser.parseFiltersQueryParameter(monitor.filters(), scope);

        List<FilterNode> items = new ArrayList<>();
        if (!own.root().items().isEmpty()) {
            items.add(own.root());
        }

        for (Exclusion exclusion : exclusions) {
            if (!exclusion.enabled()) {
                continue;
            }

            FilterGroup excluded = FilterParser.parseFiltersQueryParameter(exclusion.filters(), scope).root();
            if (!excluded.items().isEmpty()) {
                items.add(new FilterGroup(excluded.connector(), !excluded.negated(), excluded.items()));
            }
        }

        if (items.size() == 1 && items.getFirst() == own.root()) {
            return own;
        }

        return Filters.create(FilterGroup.and(items), scope);
    }

    private List<Exclusion> lockAndFind(Handle handle, long monitorId) {
        handle.createQuery("SELECT pg_advisory_xact_lock(hashtext(:key))::text")
                .bind("key", "monitor_exclusions|" + monitorId)
                .mapTo(String.class)
                .one();

        return handle.createQuery("SELECT * FROM monitor_exclusions WHERE monitor_id = :monitor_id " +
                        "ORDER BY name ASC, id ASC")
                .bind("monitor_id", monitorId)
                .map((rs, ctx) -> map(rs))
                .list();
    }

    /*
     * Checked together with the monitor and its other enabled exclusions, because that is what is run: the
     * limits of the filter parser are per set of filters, and a monitor is one query.
     */
    private String validated(MonitorEntry monitor,
                             String filters,
                             List<Exclusion> others,
                             @Nullable UUID self,
                             @Nullable String unchangedFrom) {
        if (filters == null || filters.isBlank()) {
            throw new IllegalArgumentException("An exclusion needs at least one filter.");
        }

        if (filters.length() > MAX_FILTERS_LENGTH) {
            throw new IllegalArgumentException("The filters of an exclusion cannot be longer than "
                    + MAX_FILTERS_LENGTH + " characters.");
        }

        FilterScope scope = FilterScope.tenant(monitor.organizationId(), monitor.tenantId());

        Filters parsed;
        try {
            parsed = FilterParser.parseFiltersQueryParameter(filters, scope);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("The filters of the exclusion are not valid.");
        }

        if (parsed.root().items().isEmpty()) {
            throw new IllegalArgumentException("An exclusion needs at least one filter.");
        }

        // One level is added when the exclusion is put next to the filters of the monitor.
        if (FilterParser.sizeOf(parsed.root()).depth() >= FilterParser.MAX_DEPTH) {
            throw new IllegalArgumentException("The filter groups of an exclusion cannot be nested deeper than "
                    + (FilterParser.MAX_DEPTH - 1) + " levels.");
        }

        // Read again as it is read later: the shape from before groups existed can hold a field without conditions.
        String stored = FilterParser.serialize(parsed);
        try {
            FilterParser.parseFiltersQueryParameter(stored, scope);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("The filters of the exclusion are not valid.");
        }

        List<Exclusion> all = new ArrayList<>();
        for (Exclusion other : others) {
            if (!other.uuid().equals(self)) {
                all.add(other);
            }
        }
        all.add(new Exclusion(UUID.randomUUID(), monitor.id(), monitor.organizationId(), monitor.tenantId(), "",
                null, true, stored, null, DateTime.now(), DateTime.now()));

        Filters effective = effectiveFilters(monitor, all);

        // A definition can have grown since. An exclusion that stays what it is can still be renamed then.
        boolean limited = unchangedFrom == null || !sameFilters(stored, unchangedFrom);

        FilterParser.Size size = FilterParser.sizeOf(effective.root());
        if (limited && size.conditions() > FilterParser.MAX_CONDITIONS) {
            throw new IllegalArgumentException("The monitor and its exclusions cannot have more than "
                    + FilterParser.MAX_CONDITIONS + " filters together.");
        }

        if (limited && size.regularExpressions() > FilterParser.MAX_REGEX_CONDITIONS) {
            throw new IllegalArgumentException("The monitor and its exclusions cannot have more than "
                    + FilterParser.MAX_REGEX_CONDITIONS + " regular expressions together.");
        }

        FilterSqlFragment sql;
        try {
            sql = FilterSql.generate(effective, MonitorEvaluation.filterProvider(MonitorType.valueOf(monitor.type())));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("The filters of the exclusion cannot be used with this monitor: "
                    + e.getMessage());
        }

        try {
            FilterValueCheck.check(nzyme.getDatabase(), effective, sql);
        } catch (FilterValueCheck.InvalidValueException e) {
            throw new IllegalArgumentException("A value of the filters cannot be used: " + e.getMessage());
        }

        return stored;
    }

    private static boolean sameFilters(String filters, String stored) {
        try {
            return FilterParser.OM.readTree(filters).equals(FilterParser.OM.readTree(stored));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static Exclusion map(ResultSet rs) throws SQLException {
        return new Exclusion(
                UUID.fromString(rs.getString("uuid")),
                rs.getLong("monitor_id"),
                UUID.fromString(rs.getString("organization_id")),
                UUID.fromString(rs.getString("tenant_id")),
                rs.getString("name"),
                rs.getString("description"),
                rs.getBoolean("enabled"),
                rs.getString("filters"),
                rs.getString("created_by_name"),
                new DateTime(rs.getTimestamp("created_at")),
                new DateTime(rs.getTimestamp("updated_at"))
        );
    }

}
