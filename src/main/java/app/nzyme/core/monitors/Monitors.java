package app.nzyme.core.monitors;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.monitoring.TimerEntryAverage;
import app.nzyme.core.monitors.connect.ConnectMonitors;
import app.nzyme.core.monitors.connect.MonitorDefinition;
import app.nzyme.core.monitors.connect.MonitorDefinitions;
import app.nzyme.core.monitors.db.MonitorEntry;
import app.nzyme.core.util.MetricNames;
import app.nzyme.core.util.filters.FilterParser;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.Filters;
import org.jdbi.v3.core.Handle;
import org.joda.time.DateTime;
import jakarta.annotation.Nullable;

import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

public class Monitors {

    public enum OrderColumn {

        NAME("name"),
        TYPE("type"),
        // Monitors that cover all taps (NULL) sort after any explicit tap count.
        TAPS("COALESCE(cardinality(taps), 2147483647)"),
        INTERVAL("interval"),
        LOOKBACK("lookback"),
        TRIGGER_CONDITION("trigger_condition"),
        ENABLED("enabled"),
        ALERTING_ENABLED("alerting_enabled"),
        ALERTED(MonitorFilters.ALERTED_EXPRESSION),
        LAST_EVENT("last_event"),
        CREATED_AT("created_at"),
        UPDATED_AT("updated_at"),
        SOURCE("source");

        private final String columnName;

        OrderColumn(String columnName) {
            this.columnName = columnName;
        }

        public String getColumnName() {
            return columnName;
        }

    }

    /*
     * Sorting of the performance list. The execution timers come from the node metrics tables, combined over all
     * nodes, so the list is sorted in memory after the join. Monitors without a timer sort last in both
     * directions. The list of monitors of a tenant is small because every monitor is executed on its interval.
     */
    public enum PerformanceOrderColumn {

        NAME(p -> p.monitor().name().toLowerCase()),
        TYPE(p -> p.monitor().type()),
        ENABLED(p -> p.monitor().enabled()),
        ALERTED(p -> p.monitor().alerted()),
        INTERVAL(p -> p.monitor().interval()),
        LAST_RUN(p -> p.monitor().lastRun() == null ? null : p.monitor().lastRun().getMillis()),
        LAST_EVENT(p -> p.monitor().lastEvent() == null ? null : p.monitor().lastEvent().getMillis()),
        TIMER_MAX(p -> p.executionTimer() == null ? null : p.executionTimer().max()),
        TIMER_MIN(p -> p.executionTimer() == null ? null : p.executionTimer().min()),
        TIMER_MEAN(p -> p.executionTimer() == null ? null : p.executionTimer().mean()),
        TIMER_P99(p -> p.executionTimer() == null ? null : p.executionTimer().p99()),
        TIMER_STDDEV(p -> p.executionTimer() == null ? null : p.executionTimer().stddev()),
        EXECUTIONS(p -> p.executionTimer() == null ? null : p.executionTimer().counter());

        private final Function<MonitorPerformanceEntry, Comparable> key;

        PerformanceOrderColumn(Function<MonitorPerformanceEntry, Comparable> key) {
            this.key = key;
        }

        @SuppressWarnings("unchecked")
        public Comparator<MonitorPerformanceEntry> comparator(OrderDirection direction) {
            Comparator<Comparable> valueOrder = direction == OrderDirection.DESC
                    ? Comparator.reverseOrder() : Comparator.naturalOrder();

            return Comparator.comparing(key, Comparator.nullsLast(valueOrder))
                    .thenComparing(p -> p.monitor().name().toLowerCase());
        }

    }

    private final NzymeNode nzyme;

    private final ConnectMonitors connect;
    private final MonitorExclusions exclusions;

    public Monitors(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.connect = new ConnectMonitors(nzyme, this);
        this.exclusions = new MonitorExclusions(nzyme);
    }

    public ConnectMonitors connect() {
        return connect;
    }

    public MonitorExclusions exclusions() {
        return exclusions;
    }

    public Optional<MonitorEntry> find(UUID id) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT *, " +
                                "COALESCE(last_event > NOW() - (interval * INTERVAL '1 minute'), false) AS alerted " +
                                "FROM monitors WHERE uuid = :uuid")
                        .bind("uuid", id)
                        .mapTo(MonitorEntry.class)
                        .findOne()
        );
    }

    public List<MonitorEntry> findAllMonitorsOfAllTenants() {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT *, " +
                                "COALESCE(last_event > NOW() - (interval * INTERVAL '1 minute'), false) AS alerted " +
                                "FROM monitors")
                        .mapTo(MonitorEntry.class)
                        .list()
        );
    }

    public long countAllMonitorsOfTenant(UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM monitors WHERE organization_id = :organization_id " +
                                "AND tenant_id = :tenant_id")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .mapTo(Long.class)
                        .one()
        );
    }

    public List<MonitorEntry> findAllMonitorsOfTenant(UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT *, " + MonitorFilters.ALERTED_EXPRESSION + " AS alerted " +
                                "FROM monitors WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                "ORDER BY name ASC")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .mapTo(MonitorEntry.class)
                        .list()
        );
    }

    public List<MonitorPerformanceEntry> findAllMonitorsOfTenantWithPerformance(UUID organizationId,
                                                                                UUID tenantId,
                                                                                PerformanceOrderColumn orderColumn,
                                                                                OrderDirection orderDirection,
                                                                                int offset,
                                                                                int limit) {
        Map<String, TimerEntryAverage> timers = nzyme.getClusterManager()
                .findLatestClusterTimersWithPrefix(MetricNames.MONITOR_EXECUTION_TIMER_DATABASE_PREFIX);

        return findAllMonitorsOfTenant(organizationId, tenantId).stream()
                .map(m -> MonitorPerformanceEntry.create(
                        m, timers.get(MetricNames.MONITOR_EXECUTION_TIMER_DATABASE_PREFIX + m.uuid())
                ))
                .sorted(orderColumn.comparator(orderDirection))
                .skip(offset)
                .limit(limit)
                .toList();
    }

    public long countAllMonitorsOfType(MonitorType type, UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM monitors WHERE type = :type AND " +
                                "organization_id = :organization_id AND tenant_id = :tenant_id")
                        .bind("type", type)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .mapTo(Long.class)
                        .one()
        );
    }

    public List<MonitorEntry> findAllMonitorsOfType(MonitorType type,
                                                    UUID organizationId,
                                                    UUID tenantId,
                                                    int offset,
                                                    int limit) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT *, " +
                                "COALESCE(last_event > NOW() - (interval * INTERVAL '1 minute'), false) AS alerted " +
                                "FROM monitors WHERE type = :type AND organization_id = :organization_id " +
                                "AND tenant_id = :tenant_id ORDER BY name ASC LIMIT :limit OFFSET :offset")
                        .bind("type", type)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("offset", offset)
                        .bind("limit", limit)
                        .mapTo(MonitorEntry.class)
                        .list()
        );
    }

    public long countAllMonitorsOfTypes(List<MonitorType> types,
                                        @Nullable MonitorSource source,
                                        Filters filters,
                                        UUID organizationId,
                                        UUID tenantId) {
        if (types.isEmpty()) {
            return 0;
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new MonitorFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) FROM monitors WHERE type IN (<types>) AND " +
                                "organization_id = :organization_id AND tenant_id = :tenant_id " +
                                "AND (:source::text IS NULL OR source = :source) " +
                                filterFragment.whereSql())
                        .bindList("types", types.stream().map(MonitorType::name).toList())
                        .bind("source", source == null ? null : source.name())
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bindMap(filterFragment.bindings())
                        .mapTo(Long.class)
                        .one()
        );
    }

    public List<MonitorEntry> findAllMonitorsOfTypes(List<MonitorType> types,
                                                     @Nullable MonitorSource source,
                                                     Filters filters,
                                                     OrderColumn orderColumn,
                                                     OrderDirection orderDirection,
                                                     UUID organizationId,
                                                     UUID tenantId,
                                                     int offset,
                                                     int limit) {
        if (types.isEmpty()) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new MonitorFilters());

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT *, " + MonitorFilters.ALERTED_EXPRESSION + " AS alerted " +
                                "FROM monitors WHERE type IN (<types>) AND organization_id = :organization_id " +
                                "AND tenant_id = :tenant_id AND (:source::text IS NULL OR source = :source) " +
                                filterFragment.whereSql() +
                                "ORDER BY <order_column> <order_direction>, name ASC LIMIT :limit OFFSET :offset")
                        .bindList("types", types.stream().map(MonitorType::name).toList())
                        .bind("source", source == null ? null : source.name())
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bindMap(filterFragment.bindings())
                        .bind("offset", offset)
                        .bind("limit", limit)
                        .define("order_column", orderColumn.getColumnName())
                        .define("order_direction", orderDirection)
                        .mapTo(MonitorEntry.class)
                        .list()
        );
    }

    public void createMonitor(MonitorType type,
                              String name,
                              String description,
                              @Nullable List<UUID> taps,
                              @Nullable UUID locationId,
                              int triggerCondition,
                              int interval,
                              int lookback,
                              boolean alertingEnabled,
                              Filters filters,
                              UUID organizationId,
                              UUID tenantId) {
        String[] tapsArray;
        if (taps != null) {
            tapsArray = taps.stream()
                    .map(UUID::toString)
                    .toArray(String[]::new);
        } else {
            tapsArray = null;
        }

        String filtersString = FilterParser.serialize(filters);

        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("INSERT INTO monitors(uuid, organization_id, tenant_id, enabled, enabled_at, " +
                                "type, name, description, taps, location_id, trigger_condition, interval, " +
                                "lookback, alerting_enabled, filters, created_at, updated_at) VALUES(:uuid, " +
                                ":organization_id, :tenant_id, true, NOW(), :type, :name, :description, :taps, " +
                                ":location_id, :trigger_condition, :interval, :lookback, :alerting_enabled, " +
                                ":filters::jsonb, NOW(), NOW())")
                        .bind("uuid", UUID.randomUUID())
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("type", type)
                        .bind("name", name)
                        .bind("description", description)
                        .bindBySqlType("taps", tapsArray, Types.ARRAY)
                        .bindByType("location_id", locationId, UUID.class)
                        .bind("trigger_condition", triggerCondition)
                        .bind("interval", interval)
                        .bind("lookback", lookback)
                        .bind("alerting_enabled", alertingEnabled)
                        .bind("filters", filtersString)
                        .execute()
        );

    }

    public void updateMonitorMetaInformation(UUID id,
                                             String name,
                                             String description,
                                             @Nullable UUID locationId,
                                             int triggerCondition,
                                             int interval,
                                             int lookback) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE MONITORS set name = :name, description = :description, " +
                                "location_id = :location_id, trigger_condition = :trigger_condition, " +
                                "interval = :interval, lookback = :lookback, updated_at = NOW() " +
                                "WHERE uuid = :uuid")
                        .bind("uuid", id)
                        .bind("name", name)
                        .bind("description", description)
                        .bindByType("location_id", locationId, UUID.class)
                        .bind("trigger_condition", triggerCondition)
                        .bind("interval", interval)
                        .bind("lookback", lookback)
                        .execute()
        );

    }

    public void updateMonitorFilterInformation(UUID id, @Nullable List<UUID> taps, Filters filters) {
        String[] tapsArray;
        if (taps != null) {
            tapsArray = taps.stream()
                    .map(UUID::toString)
                    .toArray(String[]::new);
        } else {
            tapsArray = null;
        }

        String filtersString = FilterParser.serialize(filters);

        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE MONITORS SET taps = :taps, filters = :filters::jsonb, " +
                                "updated_at = NOW() WHERE uuid = :uuid")
                        .bind("uuid", id)
                        .bindBySqlType("taps", tapsArray, Types.ARRAY)
                        .bind("filters", filtersString)
                        .execute()
        );

    }

    // Empty if the tenant has a monitor of another type under the ID, left from an earlier definition.
    public Optional<MonitorEntry> enableConnectMonitor(MonitorDefinition definition,
                                             long version,
                                             @Nullable List<UUID> taps,
                                             UUID organizationId,
                                             UUID tenantId) {
        String[] tapsArray = taps == null ? null : taps.stream().map(UUID::toString).toArray(String[]::new);

        return nzyme.getDatabase().inTransaction(handle -> {
            handle.createUpdate("INSERT INTO monitors(uuid, organization_id, tenant_id, enabled, enabled_at, " +
                            "type, name, description, taps, trigger_condition, interval, lookback, " +
                            "alerting_enabled, filters, source, connect_id, connect_version, created_at, " +
                            "updated_at) VALUES(:uuid, :organization_id, :tenant_id, false, NULL, :type, :name, " +
                            ":description, :taps, :trigger_condition, :interval, :lookback, :alerting_enabled, " +
                            ":filters::jsonb, :source, :connect_id, :connect_version, NOW(), NOW()) " +
                            "ON CONFLICT (tenant_id, connect_id) WHERE connect_id IS NOT NULL DO NOTHING")
                    .bind("uuid", UUID.randomUUID())
                    .bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .bind("type", definition.type())
                    .bind("name", definition.name())
                    .bind("description", definition.description())
                    .bindBySqlType("taps", tapsArray, Types.ARRAY)
                    .bind("trigger_condition", definition.triggerCondition())
                    .bind("interval", definition.interval())
                    .bind("lookback", definition.lookback())
                    .bind("alerting_enabled", definition.alertingEnabled())
                    .bind("filters", definition.filters())
                    .bind("source", MonitorSource.CONNECT)
                    .bind("connect_id", definition.id())
                    .bind("connect_version", version)
                    .execute();

            return handle.createQuery("UPDATE monitors SET enabled = true, " +
                            "enabled_at = CASE WHEN enabled THEN enabled_at ELSE NOW() END " +
                            "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                            "AND connect_id = :connect_id AND type = :type RETURNING *, " +
                            MonitorFilters.ALERTED_EXPRESSION + " AS alerted")
                    .bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .bind("connect_id", definition.id())
                    .bind("type", definition.type())
                    .mapTo(MonitorEntry.class)
                    .findOne();
        });
    }

    public List<MonitorEntry> findConnectMonitorsOfTenant(UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT *, " + MonitorFilters.ALERTED_EXPRESSION + " AS alerted " +
                                "FROM monitors WHERE organization_id = :organization_id " +
                                "AND tenant_id = :tenant_id AND connect_id IS NOT NULL")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .mapTo(MonitorEntry.class)
                        .list()
        );
    }

    public void setMonitorEnabled(UUID id, boolean enabled) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE monitors SET " +
                                "enabled_at = CASE WHEN :enabled AND NOT enabled THEN NOW() ELSE enabled_at END, " +
                                "enabled = :enabled, updated_at = NOW() WHERE uuid = :uuid")
                        .bind("uuid", id)
                        .bind("enabled", enabled)
                        .execute()
        );
    }

    public void updateConnectMonitorSettings(UUID id,
                                             @Nullable UUID locationId,
                                             int triggerCondition,
                                             int interval,
                                             int lookback,
                                             boolean defaultsCustomized) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE monitors SET location_id = :location_id, " +
                                "trigger_condition = :trigger_condition, interval = :interval, " +
                                "lookback = :lookback, connect_defaults_customized = :customized, " +
                                "updated_at = NOW() WHERE uuid = :uuid AND connect_id IS NOT NULL")
                        .bind("uuid", id)
                        .bindByType("location_id", locationId, UUID.class)
                        .bind("trigger_condition", triggerCondition)
                        .bind("interval", interval)
                        .bind("lookback", lookback)
                        .bind("customized", defaultsCustomized)
                        .execute()
        );
    }

    public int setAlerting(List<MonitorEntry> monitors, boolean enabled) {
        List<UUID> following = new ArrayList<>();
        List<UUID> customized = new ArrayList<>();
        int changed = 0;

        for (MonitorEntry monitor : monitors) {
            boolean differs = monitor.alertingEnabled() != enabled;

            // Without its definition there is nothing to compare with.
            boolean leavesDefinition = monitor.fromConnect() && connect.definitionOf(monitor)
                    .map(definition -> definition.alertingEnabled() != enabled)
                    .orElse(differs || monitor.connectAlertingCustomized());

            (leavesDefinition ? customized : following).add(monitor.uuid());
            if (differs) {
                changed++;
            }
        }

        nzyme.getDatabase().useTransaction(handle -> {
            writeAlerting(handle, following, enabled, false);
            writeAlerting(handle, customized, enabled, true);
        });

        return changed;
    }

    private static void writeAlerting(Handle handle, List<UUID> uuids, boolean enabled, boolean customized) {
        if (uuids.isEmpty()) {
            return;
        }

        handle.createUpdate("UPDATE monitors SET alerting_enabled = :enabled, " +
                        "connect_alerting_customized = :customized, updated_at = NOW() " +
                        "WHERE uuid = ANY(:uuids) AND (alerting_enabled IS DISTINCT FROM :enabled " +
                        "OR connect_alerting_customized IS DISTINCT FROM :customized)")
                .bindArray("uuids", UUID.class, uuids)
                .bind("enabled", enabled)
                .bind("customized", customized)
                .execute();
    }

    public void updateMonitorTaps(UUID id, @Nullable List<UUID> taps) {
        String[] tapsArray = taps == null ? null : taps.stream().map(UUID::toString).toArray(String[]::new);

        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE monitors SET taps = :taps, updated_at = NOW() WHERE uuid = :uuid")
                        .bind("uuid", id)
                        .bindBySqlType("taps", tapsArray, Types.ARRAY)
                        .execute()
        );
    }

    public int applyDefinitions(MonitorDefinitions definitions) {
        if (definitions.definitions().isEmpty()) {
            return 0;
        }

        List<Map<String, Object>> rows = definitions.definitions().stream()
                .map(d -> {
                    Map<String, Object> row = new HashMap<>();
                    row.put("id", d.id());
                    row.put("type", d.type().name());
                    row.put("name", d.name());
                    row.put("description", d.description());
                    row.put("filters", d.filters());
                    row.put("trigger_condition", d.triggerCondition());
                    row.put("interval", d.interval());
                    row.put("lookback", d.lookback());
                    row.put("alerting_enabled", d.alertingEnabled());
                    return row;
                })
                .toList();

        String from = "FROM JSONB_TO_RECORDSET(CAST(:definitions AS jsonb)) AS d(id text, type text, " +
                "name text, description text, filters text, trigger_condition integer, " +
                "\"interval\" integer, lookback integer, alerting_enabled boolean) " +
                "WHERE m.connect_id = d.id AND m.type = d.type " +
                "AND (m.connect_version IS NULL OR m.connect_version < :version)";

        String json = FilterParser.OM.writeValueAsString(rows);

        // Two statements, so that only monitors with a change are counted and get a new time of their last update.
        return nzyme.getDatabase().inTransaction(handle -> {
            int changed = handle.createUpdate("UPDATE monitors m SET name = d.name, " +
                            "description = d.description, filters = d.filters::jsonb, " +
                            "connect_version = :version, updated_at = NOW(), " +
                            "trigger_condition = CASE WHEN m.connect_defaults_customized " +
                            "THEN m.trigger_condition ELSE d.trigger_condition END, " +
                            "interval = CASE WHEN m.connect_defaults_customized " +
                            "THEN m.interval ELSE d.interval END, " +
                            "lookback = CASE WHEN m.connect_defaults_customized " +
                            "THEN m.lookback ELSE d.lookback END, " +
                            "alerting_enabled = CASE WHEN m.connect_alerting_customized " +
                            "THEN m.alerting_enabled ELSE d.alerting_enabled END " +
                            from + " AND (m.name IS DISTINCT FROM d.name " +
                            "OR m.description IS DISTINCT FROM d.description " +
                            "OR m.filters IS DISTINCT FROM d.filters::jsonb " +
                            "OR (NOT m.connect_defaults_customized " +
                            "AND (m.trigger_condition IS DISTINCT FROM d.trigger_condition " +
                            "OR m.interval IS DISTINCT FROM d.interval " +
                            "OR m.lookback IS DISTINCT FROM d.lookback)) " +
                            "OR (NOT m.connect_alerting_customized " +
                            "AND m.alerting_enabled IS DISTINCT FROM d.alerting_enabled))")
                    .bind("definitions", json)
                    .bind("version", definitions.version())
                    .execute();

            handle.createUpdate("UPDATE monitors m SET connect_version = :version " + from)
                    .bind("definitions", json)
                    .bind("version", definitions.version())
                    .execute();

            return changed;
        });
    }

    public void deleteMonitor(UUID id) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("DELETE FROM monitors WHERE uuid = :uuid")
                        .bind("uuid", id)
                        .execute()
        );
    }

    public List<MonitorEntry> findMonitorsOfTenant(List<UUID> uuids, UUID organizationId, UUID tenantId) {
        if (uuids.isEmpty()) {
            return List.of();
        }

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT *, " + MonitorFilters.ALERTED_EXPRESSION + " AS alerted " +
                                "FROM monitors WHERE uuid = ANY(:uuids) " +
                                "AND organization_id = :organization_id AND tenant_id = :tenant_id")
                        .bindArray("uuids", UUID.class, uuids)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .mapTo(MonitorEntry.class)
                        .list()
        );
    }

    public int setMonitorsEnabled(List<UUID> uuids, boolean enabled) {
        if (uuids.isEmpty()) {
            return 0;
        }

        return nzyme.getDatabase().withHandle(handle ->
                handle.createUpdate("UPDATE monitors SET " +
                                "enabled_at = CASE WHEN :enabled THEN NOW() ELSE enabled_at END, " +
                                "enabled = :enabled, updated_at = NOW() " +
                                "WHERE uuid = ANY(:uuids) AND enabled IS DISTINCT FROM :enabled")
                        .bindArray("uuids", UUID.class, uuids)
                        .bind("enabled", enabled)
                        .execute()
        );
    }

    public int deleteMonitors(List<UUID> uuids) {
        if (uuids.isEmpty()) {
            return 0;
        }

        return nzyme.getDatabase().withHandle(handle ->
                handle.createUpdate("DELETE FROM monitors WHERE uuid = ANY(:uuids)")
                        .bindArray("uuids", UUID.class, uuids)
                        .execute()
        );
    }

    public void setLastEventOfMonitor(UUID id, DateTime lastEvent) {
        nzyme.getDatabase().useHandle(handle ->
                // Never moved back: a monitor is also evaluated for the time of data that a tap delivered late.
                handle.createUpdate("UPDATE monitors SET last_event = GREATEST(last_event, :last_event) WHERE uuid = :uuid")
                        .bind("uuid", id)
                        .bind("last_event", lastEvent)
                        .execute()
        );
    }

    public void setLastExecutionTimeOfMonitor(UUID id, DateTime lastRun, boolean timedOut) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE monitors SET last_run = :last_run, evaluation_timed_out = :timed_out, " +
                                "evaluation_timed_out_at = CASE WHEN :timed_out THEN :last_run " +
                                "ELSE evaluation_timed_out_at END WHERE uuid = :uuid")
                        .bind("uuid", id)
                        .bind("last_run", lastRun)
                        .bind("timed_out", timedOut)
                        .execute()
        );
    }

    public record EvaluationTimeout(int interval, boolean lastRunTimedOut, DateTime timedOutAt) {}

    public List<EvaluationTimeout> findEvaluationTimeouts(DateTime since) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT interval, evaluation_timed_out, evaluation_timed_out_at FROM monitors " +
                                "WHERE enabled = true AND evaluation_timed_out_at IS NOT NULL " +
                                "AND (evaluation_timed_out = true OR evaluation_timed_out_at > :since)")
                        .bind("since", since)
                        .map((rs, ctx) -> new EvaluationTimeout(
                                rs.getInt("interval"),
                                rs.getBoolean("evaluation_timed_out"),
                                new DateTime(rs.getTimestamp("evaluation_timed_out_at"))
                        ))
                        .list()
        );
    }

    public void setMonitorStatus(UUID id, MonitorStatus status) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE monitors SET status = :status, status_changed_at = NOW() " +
                                "WHERE uuid = :uuid")
                        .bind("uuid", id)
                        .bind("status", status)
                        .execute()
        );
    }

    public void onTapDeleted(UUID tapId) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE monitors SET taps = ARRAY_REMOVE(taps, :tap_id)")
                        .bind("tap_id", tapId.toString())
                        .execute()
        );
    }

}
