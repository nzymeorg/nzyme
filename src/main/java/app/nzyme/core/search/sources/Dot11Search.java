package app.nzyme.core.search.sources;

import app.nzyme.core.dot11.bandits.BanditCondition;
import app.nzyme.core.dot11.bandits.BanditDefinition;
import app.nzyme.core.dot11.bandits.BanditDefinitions;
import app.nzyme.core.dot11.bandits.BanditRule;
import app.nzyme.core.dot11.bandits.BanditSource;
import app.nzyme.core.dot11.bandits.DeviceRecognitions;
import app.nzyme.core.rest.responses.search.SearchHitResponse;
import app.nzyme.core.search.SearchConditions;
import app.nzyme.core.search.SearchScope;
import app.nzyme.core.search.SearchSource;
import app.nzyme.core.search.SearchTerm;
import app.nzyme.core.search.SearchWindow;
import app.nzyme.core.search.SqlSearchSource;
import app.nzyme.plugin.Subsystem;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import org.jdbi.v3.core.Handle;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Supplier;

public class Dot11Search {

    public static List<SearchSource> sources(BiFunction<UUID, UUID, Optional<BanditDefinitions>> banditCatalog,
                                             Supplier<Optional<BanditDefinitions>> deviceCatalog) {
        return List.of(new Monitoring(banditCatalog), new DeviceDefinitions(deviceCatalog), new DetectedBandits(),
                new AccessPoints(deviceCatalog), new Networks(), new Clients(), new ProbeRequests());
    }

    private static boolean recorded(SearchScope scope) {
        return scope.hasSubsystem(Subsystem.DOT11) && scope.hasTaps();
    }

    private static class Monitoring extends SqlSearchSource {

        private final BiFunction<UUID, UUID, Optional<BanditDefinitions>> banditCatalog;

        private Monitoring(BiFunction<UUID, UUID, Optional<BanditDefinitions>> banditCatalog) {
            this.banditCatalog = banditCatalog;
        }

        @Override
        public String id() {
            return "dot11_monitoring";
        }

        @Override
        public String title() {
            return "WiFi Monitoring";
        }

        @Override
        public boolean applies(SearchTerm term, SearchScope scope) {
            return scope.hasSubsystem(Subsystem.DOT11) && scope.hasPermission("dot11_monitoring_manage");
        }

        @Override
        public Result search(Handle handle, Request request) {
            SearchTerm term = request.term();
            List<SearchHitResponse> hits = Lists.newArrayList();

            SearchConditions networks = new SearchConditions(term)
                    .uuid("n.uuid")
                    .contains("n.ssid")
                    .custom("EXISTS (SELECT 1 FROM dot11_monitored_networks_bssids b "
                            + "WHERE b.monitored_network_id = n.id AND b.bssid = :s_mac)", SearchTerm.Kind.MAC)
                    .custom("EXISTS (SELECT 1 FROM dot11_monitored_networks_bssids b "
                            + "WHERE b.monitored_network_id = n.id AND b.bssid LIKE :s_mac_prefix)",
                            SearchTerm.Kind.MAC_PREFIX)
                    .custom("EXISTS (SELECT 1 FROM dot11_monitored_networks_bssids b "
                            + "JOIN dot11_monitored_networks_fingerprints f ON f.monitored_network_bssid_id = b.id "
                            + "WHERE b.monitored_network_id = n.id AND f.fingerprint = :s_lower)",
                            SearchTerm.Kind.HASH)
                    .custom("EXISTS (SELECT 1 FROM dot11_monitored_networks_restricted_substrings r "
                            + "WHERE r.monitored_network_id = n.id AND r.substring ILIKE :s_contains)")
                    .custom("EXISTS (SELECT 1 FROM dot11_monitored_networks_allowed_similar_ssids a "
                            + "WHERE a.monitored_network_id = n.id AND a.ssid ILIKE :s_contains)");

            for (Map<String, Object> row : rows(handle, "SELECT n.uuid, n.ssid, n.enabled, n.updated_at "
                    + "FROM dot11_monitored_networks n "
                    + "WHERE n.organization_id = :organization_id AND n.tenant_id = :tenant_id "
                    + "AND " + networks.sql() + " "
                    + "ORDER BY " + bestFirst("n.ssid") + ", n.ssid ASC, n.uuid ASC LIMIT :cap", networks, request)) {
                hits.add(hit(
                        "DOT11_MONITORED_NETWORK",
                        text(row, "ssid"),
                        "Monitored network",
                        facts(term)
                                .add("Monitoring", bool(row, "enabled") ? "Enabled" : "Disabled")
                                .add("BSSID", term.is(SearchTerm.Kind.MAC) ? term.mac() : null)
                                .build(),
                        time(row, "updated_at"),
                        term.is(SearchTerm.Kind.MAC) ? SCORE_EXACT : score(term, text(row, "ssid"), text(row, "uuid")),
                        link("DOT11_MONITORED_NETWORK", "uuid", text(row, "uuid"))
                ));
            }

            if (term.isAnyOf(SearchTerm.Kind.MAC, SearchTerm.Kind.MAC_PREFIX)) {
                SearchConditions clients = new SearchConditions(term).mac("kc.mac");

                for (Map<String, Object> row : rows(handle, "SELECT kc.mac, kc.is_approved, kc.last_seen, "
                        + "n.uuid AS network_uuid, n.ssid FROM dot11_known_clients kc "
                        + "JOIN dot11_monitored_networks n ON n.id = kc.monitored_network_id "
                        + "WHERE n.organization_id = :organization_id AND n.tenant_id = :tenant_id "
                        + "AND " + clients.sql() + " "
                        + "ORDER BY kc.last_seen DESC, kc.uuid ASC LIMIT :cap", clients, request)) {
                    hits.add(hit(
                            "DOT11_KNOWN_CLIENT",
                            text(row, "mac"),
                            "Known client of monitored network " + text(row, "ssid"),
                            facts(term).add("Approved", bool(row, "is_approved") ? "Yes" : "No").build(),
                            time(row, "last_seen"),
                            score(term, text(row, "mac")),
                            link("DOT11_MONITORED_CLIENTS", "uuid", text(row, "network_uuid"))
                    ));
                }

                SearchConditions hidden = new SearchConditions(term).mac("h.bssid");

                for (Map<String, Object> row : rows(handle, "SELECT h.bssid, h.is_approved, h.last_seen "
                        + "FROM dot11_known_hidden_access_points h "
                        + "WHERE h.organization_id = :organization_id AND h.tenant_id = :tenant_id "
                        + "AND " + hidden.sql() + " "
                        + "ORDER BY h.last_seen DESC, h.bssid ASC LIMIT :cap", hidden, request)) {
                    hits.add(hit(
                            "DOT11_HIDDEN_ACCESS_POINT",
                            text(row, "bssid"),
                            "Hidden access point",
                            facts(term).add("Approved", bool(row, "is_approved") ? "Yes" : "No").build(),
                            time(row, "last_seen"),
                            score(term, text(row, "bssid")),
                            link("DOT11_HIDDEN_ACCESS_POINTS")
                    ));
                }
            }

            if (!term.isIdentifier()) {
                SearchConditions ssid = new SearchConditions(term).contains("k.ssid");

                for (Map<String, Object> row : rows(handle, "SELECT k.ssid, k.is_approved, k.last_seen "
                        + "FROM dot11_known_networks k "
                        + "WHERE k.organization_id = :organization_id AND k.tenant_id = :tenant_id "
                        + "AND " + ssid.sql() + " "
                        + "ORDER BY " + bestFirst("k.ssid") + ", k.last_seen DESC, k.uuid ASC LIMIT :cap", ssid, request)) {
                    hits.add(hit(
                            "DOT11_KNOWN_NETWORK",
                            text(row, "ssid"),
                            "Known network",
                            facts(term).add("Approved", bool(row, "is_approved") ? "Yes" : "No").build(),
                            time(row, "last_seen"),
                            score(term, text(row, "ssid")),
                            link("DOT11_KNOWN_NETWORKS")
                    ));
                }

                SearchConditions probes = new SearchConditions(term).contains("p.ssid", "p.notes");

                for (Map<String, Object> row : rows(handle, "SELECT p.ssid, p.notes, p.updated_at "
                        + "FROM dot11_monitored_probereqs p "
                        + "WHERE p.organization_id = :organization_id AND p.tenant_id = :tenant_id "
                        + "AND " + probes.sql() + " "
                        + "ORDER BY " + bestFirst("p.ssid") + ", p.ssid ASC, p.uuid ASC LIMIT :cap", probes, request)) {
                    hits.add(hit(
                            "DOT11_MONITORED_PROBE_REQUEST",
                            text(row, "ssid"),
                            "Monitored probe request",
                            facts(term).add("Notes", row.get("notes")).build(),
                            time(row, "updated_at"),
                            score(term, text(row, "ssid")),
                            link("DOT11_MONITORED_PROBE_REQUESTS")
                    ));
                }
            }

            SearchConditions bandits = new SearchConditions(term)
                    .uuid("b.uuid")
                    .contains("b.name", "b.description")
                    .custom("EXISTS (SELECT 1 FROM jsonb_array_elements(b.rules) AS r(rule), "
                            + "jsonb_array_elements(r.rule->'conditions') AS c(condition) "
                            + "WHERE c.condition->>'observable' LIKE 'fingerprint%' "
                            + "AND jsonb_exists(c.condition->'values', :s_lower))", SearchTerm.Kind.HASH);

            for (Map<String, Object> row : rows(handle, "SELECT b.uuid, b.name, b.description, b.updated_at "
                    + "FROM dot11_bandits b "
                    + "WHERE b.organization_id = :organization_id AND b.tenant_id = :tenant_id "
                    + "AND " + bandits.sql() + " "
                    + "ORDER BY " + bestFirst("b.name") + ", b.name ASC, b.uuid ASC LIMIT :cap", bandits, request)) {
                hits.add(hit(
                        "DOT11_BANDIT",
                        text(row, "name"),
                        text(row, "description"),
                        facts(term).add("Source", BanditSource.CUSTOM.title()).build(),
                        time(row, "updated_at"),
                        term.is(SearchTerm.Kind.HASH) ? SCORE_EXACT : score(term, text(row, "name"), text(row, "uuid")),
                        link("DOT11_BANDIT", "uuid", text(row, "uuid"))
                ));
            }

            hits.addAll(connectBandits(request));

            SearchConditions exclusions = new SearchConditions(term)
                    .uuid("e.uuid")
                    .mac("e.bssid")
                    .custom("e.fingerprint = :s_lower", SearchTerm.Kind.HASH);
            if (!term.isIdentifier()) {
                exclusions.contains("e.name", "e.description");
            }

            if (!exclusions.isEmpty()) {
                for (Map<String, Object> row : rows(handle, "SELECT e.uuid, e.name, e.enabled, e.bssid, "
                        + "e.fingerprint, e.updated_at FROM dot11_advertisement_exclusions e "
                        + "WHERE e.organization_id = :organization_id AND e.tenant_id = :tenant_id "
                        + "AND " + exclusions.sql() + " "
                        + "ORDER BY " + bestFirst("e.name") + ", e.name ASC, e.uuid ASC LIMIT :cap", exclusions, request)) {
                    hits.add(hit(
                            "EXCLUSION",
                            text(row, "name"),
                            "Advertisement anomaly exclusion",
                            facts(term)
                                    .add("Matches", row.get("bssid") != null ? row.get("bssid") : row.get("fingerprint"))
                                    .add("State", bool(row, "enabled") ? "Enabled" : "Disabled")
                                    .build(),
                            time(row, "updated_at"),
                            score(term, text(row, "name"), text(row, "uuid"), text(row, "bssid"),
                                    text(row, "fingerprint")),
                            link("DOT11_ADVERTISEMENT_EXCLUSION", "uuid", text(row, "uuid"))
                    ));
                }
            }

            SearchConditions banditExclusions = new SearchConditions(term)
                    .uuid("e.uuid")
                    .mac("e.bssid")
                    .custom("e.fingerprint = :s_lower", SearchTerm.Kind.HASH)
                    .custom("lower(e.device_id) = :s_lower", SearchTerm.Kind.HASH);
            if (!term.isIdentifier()) {
                banditExclusions.contains("e.name", "e.description", "e.bandit_name", "e.ssid", "e.device_id");
            }

            if (!banditExclusions.isEmpty()) {
                for (Map<String, Object> row : rows(handle, "SELECT e.uuid, e.name, e.enabled, e.bandit_name, "
                        + "e.bssid, e.ssid, e.fingerprint, e.device_id, e.updated_at "
                        + "FROM dot11_bandit_exclusions e "
                        + "WHERE e.organization_id = :organization_id AND e.tenant_id = :tenant_id "
                        + "AND " + banditExclusions.sql() + " "
                        + "ORDER BY " + bestFirst("e.name") + ", e.name ASC, e.uuid ASC LIMIT :cap",
                        banditExclusions, request)) {
                    hits.add(hit(
                            "EXCLUSION",
                            text(row, "name"),
                            "Bandit exclusion",
                            facts(term)
                                    .add("Bandit", row.get("bandit_name"))
                                    .add("BSSID", row.get("bssid"))
                                    .add("SSID", row.get("ssid"))
                                    .add("Fingerprint", row.get("fingerprint"))
                                    .add("Device ID", row.get("device_id"))
                                    .add("State", bool(row, "enabled") ? "Enabled" : "Disabled")
                                    .build(),
                            time(row, "updated_at"),
                            score(term, text(row, "name"), text(row, "uuid"), text(row, "bssid"),
                                    text(row, "fingerprint"), text(row, "device_id")),
                            link("DOT11_BANDIT_EXCLUSION", "uuid", text(row, "uuid"))
                    ));
                }
            }

            SearchConditions deviceExclusions = new SearchConditions(term)
                    .uuid("e.uuid")
                    .mac("e.bssid");
            if (!term.isIdentifier()) {
                deviceExclusions.contains("e.name", "e.description", "e.definition_name");
            }

            if (!deviceExclusions.isEmpty()) {
                for (Map<String, Object> row : rows(handle, "SELECT e.uuid, e.name, e.enabled, e.definition_name, "
                        + "e.bssid, e.updated_at FROM dot11_device_recognition_exclusions e "
                        + "WHERE e.organization_id = :organization_id AND e.tenant_id = :tenant_id "
                        + "AND " + deviceExclusions.sql() + " "
                        + "ORDER BY " + bestFirst("e.name") + ", e.name ASC, e.uuid ASC LIMIT :cap",
                        deviceExclusions, request)) {
                    hits.add(hit(
                            "EXCLUSION",
                            text(row, "name"),
                            "Device definition exclusion",
                            facts(term)
                                    .add("Device", row.get("definition_name"))
                                    .add("BSSID", row.get("bssid"))
                                    .add("State", bool(row, "enabled") ? "Enabled" : "Disabled")
                                    .build(),
                            time(row, "updated_at"),
                            score(term, text(row, "name"), text(row, "uuid"), text(row, "bssid")),
                            link("DOT11_DEVICE_EXCLUSION", "uuid", text(row, "uuid"))
                    ));
                }
            }

            return merged(hits, request);
        }

        private List<SearchHitResponse> connectBandits(Request request) {
            SearchTerm term = request.term();
            Optional<BanditDefinitions> catalog = banditCatalog
                    .apply(request.scope().organizationId(), request.scope().tenantId());
            if (catalog.isEmpty()) {
                return List.of();
            }

            Comparator<BanditDefinition> bestFirst = Comparator
                    .comparing((BanditDefinition d) -> !d.name().toLowerCase(Locale.ROOT).equals(term.lower()))
                    .thenComparing(d -> !d.name().toLowerCase(Locale.ROOT).startsWith(term.lower()))
                    .thenComparing(d -> d.name().toLowerCase(Locale.ROOT))
                    .thenComparing(BanditDefinition::id);

            return catalog.get().bandits().stream()
                    .filter(definition -> matches(definition, term))
                    .sorted(bestFirst)
                    .limit(request.offset() + request.limit() + 1)
                    .map(definition -> hit(
                            "DOT11_BANDIT",
                            definition.name(),
                            definition.description(),
                            facts(term)
                                    .add("Category", definition.category())
                                    .add("Source", BanditSource.CONNECT.title())
                                    .build(),
                            null,
                            term.is(SearchTerm.Kind.HASH)
                                    ? SCORE_EXACT : score(term, definition.name(), definition.id()),
                            link("DOT11_CONNECT_BANDIT", "id", definition.id())
                    ))
                    .toList();
        }

        private static boolean matches(BanditDefinition definition, SearchTerm term) {
            if (term.is(SearchTerm.Kind.HASH)) {
                for (BanditRule rule : definition.rules()) {
                    for (BanditCondition condition : rule.conditions()) {
                        if (condition.observable().isFingerprint() && condition.values().contains(term.lower())) {
                            return true;
                        }
                    }
                }
            }

            return definition.id().equals(term.lower())
                    || definition.name().toLowerCase(Locale.ROOT).contains(term.lower())
                    || (definition.description() != null
                            && definition.description().toLowerCase(Locale.ROOT).contains(term.lower()));
        }

    }

    private static boolean named(BanditDefinition definition, SearchTerm term) {
        return definition.name().toLowerCase(Locale.ROOT).contains(term.lower())
                || (definition.category() != null
                        && definition.category().toLowerCase(Locale.ROOT).contains(term.lower()));
    }

    private static class DeviceDefinitions extends SqlSearchSource {

        private final Supplier<Optional<BanditDefinitions>> deviceCatalog;

        private DeviceDefinitions(Supplier<Optional<BanditDefinitions>> deviceCatalog) {
            this.deviceCatalog = deviceCatalog;
        }

        @Override
        public String id() {
            return "dot11_device_definitions";
        }

        @Override
        public String title() {
            return "WiFi Device Definitions";
        }

        @Override
        public boolean applies(SearchTerm term, SearchScope scope) {
            return scope.hasSubsystem(Subsystem.DOT11) && !term.isIdentifier();
        }

        @Override
        public Result search(Handle handle, Request request) {
            SearchTerm term = request.term();
            Optional<BanditDefinitions> catalog = deviceCatalog.get();
            if (catalog.isEmpty()) {
                return Result.of(List.of(), request);
            }

            Comparator<BanditDefinition> bestFirst = Comparator
                    .comparing((BanditDefinition d) -> !d.name().toLowerCase(Locale.ROOT).equals(term.lower()))
                    .thenComparing(d -> !d.name().toLowerCase(Locale.ROOT).startsWith(term.lower()))
                    .thenComparing(d -> d.name().toLowerCase(Locale.ROOT))
                    .thenComparing(BanditDefinition::id);

            List<SearchHitResponse> hits = catalog.get().definitions().stream()
                    .filter(definition -> definition.id().equals(term.lower()) || named(definition, term)
                            || (definition.description() != null
                                    && definition.description().toLowerCase(Locale.ROOT).contains(term.lower())))
                    .sorted(bestFirst)
                    .skip(request.offset())
                    .limit(request.limit() + 1)
                    .map(definition -> hit(
                            "DOT11_DEVICE_DEFINITION",
                            definition.name(),
                            definition.description(),
                            facts(term)
                                    .add("Category", definition.category())
                                    .add("Bandit", definition.bandit() ? "Yes" : "No")
                                    .build(),
                            null,
                            score(term, definition.name(), definition.id()),
                            link("DOT11_DEVICE_DEFINITION", "id", definition.id())
                    ))
                    .toList();

            return Result.of(hits, request);
        }

    }

    private static class DetectedBandits extends SqlSearchSource {

        @Override
        public String id() {
            return "dot11_bandit_detections";
        }

        @Override
        public String title() {
            return "Detected Bandits";
        }

        @Override
        public Tier tier() {
            return Tier.RECORDED;
        }

        @Override
        public boolean applies(SearchTerm term, SearchScope scope) {
            return recorded(scope);
        }

        @Override
        public Result search(Handle handle, Request request) {
            SearchTerm term = request.term();
            SearchWindow window = request.windowOr(SearchWindow.lastHours(SearchWindow.DEFAULT_SCAN_HOURS));

            SearchConditions conditions = new SearchConditions(term)
                    .uuid("d.detection_uuid")
                    .mac("d.bssid")
                    .custom("d.fingerprints @> ARRAY[:s_lower]::text[]", SearchTerm.Kind.HASH)
                    .custom("lower(d.device_id) = :s_lower", SearchTerm.Kind.HASH);
            if (!term.isIdentifier()) {
                conditions.contains("d.bandit_name", "d.device_name", "d.device_id");
            }

            if (conditions.isEmpty()) {
                return Result.of(List.of(), request, window, null);
            }

            List<SearchHitResponse> hits = Lists.newArrayList();
            for (Map<String, Object> row : rows(handle, "SELECT d.detection_uuid, d.bssid, "
                    + "NULLIF(d.device_id, '') AS device_id, "
                    + "(array_agg(d.device_name ORDER BY d.last_seen DESC, d.id DESC))[1] AS device_name, "
                    + "(array_agg(d.bandit_name ORDER BY d.last_seen DESC, d.id DESC))[1] AS bandit_name, "
                    + "max(d.last_seen) AS last_seen, count(*) AS taps FROM dot11_bandit_detections d "
                    + "WHERE d.tap_uuid IN (<taps>) AND d.last_seen >= :w_from AND d.first_seen <= :w_to "
                    + "AND " + conditions.sql() + " "
                    + "GROUP BY d.detection_uuid, d.bssid, d.device_id "
                    + "ORDER BY last_seen DESC, d.detection_uuid ASC LIMIT :limit OFFSET :offset",
                    conditions, request, window)) {
                hits.add(hit(
                        "DOT11_BANDIT_DETECTION",
                        text(row, "bandit_name"),
                        "Bandit detected at BSSID " + text(row, "bssid"),
                        facts(term)
                                .add("Device", row.get("device_name") != null ? row.get("device_name")
                                        : row.get("device_id"))
                                .add("Taps", number(row, "taps"))
                                .build(),
                        time(row, "last_seen"),
                        term.is(SearchTerm.Kind.HASH) ? SCORE_EXACT
                                : score(term, text(row, "bandit_name"), text(row, "bssid"), text(row, "detection_uuid"),
                                        text(row, "device_name"), text(row, "device_id")),
                        link("DOT11_BANDIT_DETECTION", "uuid", text(row, "detection_uuid"))
                ));
            }

            return Result.of(hits, request, window, null);
        }

    }

    private static class AccessPoints extends SqlSearchSource {

        private static final int MAXIMUM_DEVICES_OF_HIT = 3;

        private final Supplier<Optional<BanditDefinitions>> deviceCatalog;

        private AccessPoints(Supplier<Optional<BanditDefinitions>> deviceCatalog) {
            this.deviceCatalog = deviceCatalog;
        }

        @Override
        public String id() {
            return "dot11_bssids";
        }

        @Override
        public String title() {
            return "BSSIDs";
        }

        @Override
        public Tier tier() {
            return Tier.RECORDED;
        }

        @Override
        public boolean applies(SearchTerm term, SearchScope scope) {
            return recorded(scope) && (addressed(term) || term.isRecordedText());
        }

        private static boolean addressed(SearchTerm term) {
            return term.isAnyOf(SearchTerm.Kind.MAC, SearchTerm.Kind.MAC_PREFIX, SearchTerm.Kind.HASH);
        }

        @Override
        public Result search(Handle handle, Request request) {
            SearchTerm term = request.term();
            Optional<BanditDefinitions> catalog = deviceCatalog.get();

            if (!addressed(term)) {
                return recognized(handle, request, catalog);
            }

            // The index on (bssid, created_at) answers a full address over all data. Anything else is a scan.
            SearchWindow window = request.windowOr(term.is(SearchTerm.Kind.MAC)
                    ? SearchWindow.all() : SearchWindow.lastHours(SearchWindow.DEFAULT_SCAN_HOURS));

            SearchConditions conditions = new SearchConditions(term)
                    .mac("b.bssid")
                    .custom("b.fingerprints @> ARRAY[:s_lower]::text[]", SearchTerm.Kind.HASH);

            String sql = "SELECT b.bssid, max(b.created_at) AS last_seen, max(b.id) AS latest_id, max(b.oui) AS oui "
                    + "FROM dot11_bssids b "
                    + "WHERE b.tap_uuid IN (<taps>) AND b.created_at >= :w_from AND b.created_at <= :w_to "
                    + "AND " + conditions.sql() + " "
                    + "GROUP BY b.bssid ORDER BY last_seen DESC, b.bssid ASC LIMIT :limit OFFSET :offset";

            // Over all data, only the newest row of the address is read. A BSSID has one per minute.
            if (term.is(SearchTerm.Kind.MAC) && request.window() == null) {
                sql = "SELECT b.bssid, b.created_at AS last_seen, b.id AS latest_id, b.oui FROM dot11_bssids b "
                        + "WHERE b.bssid = :s_mac AND b.tap_uuid IN (<taps>) "
                        + "ORDER BY b.created_at DESC LIMIT 1 OFFSET :offset";
            }

            return Result.of(hits(handle, request, window, catalog, rows(handle, sql, conditions, request, window)),
                    request, window, null);
        }

        private Result recognized(Handle handle, Request request, Optional<BanditDefinitions> catalog) {
            SearchTerm term = request.term();
            SearchWindow window = request.windowOr(SearchWindow.lastHours(SearchWindow.DEFAULT_SCAN_HOURS));

            List<String> definitions = catalog.isEmpty() ? List.of() : catalog.get().definitions().stream()
                    .filter(definition -> named(definition, term))
                    .map(BanditDefinition::id)
                    .toList();
            if (definitions.isEmpty()) {
                return Result.of(List.of(), request, window, null);
            }

            SearchConditions none = new SearchConditions(term);
            List<Map<String, Object>> recognized = rows(handle, "SELECT r.bssid, max(r.last_seen) AS last_seen "
                    + "FROM dot11_device_recognitions r "
                    + "WHERE r.definition_id = ANY(:definitions) AND r.tap_uuid IN (<taps>) "
                    + "AND r.last_seen >= :w_from AND r.first_seen <= :w_to "
                    + "GROUP BY r.bssid ORDER BY last_seen DESC, r.bssid ASC LIMIT :limit OFFSET :offset",
                    none, request, window, query -> query.bindArray("definitions", String.class, definitions));
            if (recognized.isEmpty()) {
                return Result.of(List.of(), request, window, null);
            }

            Map<String, Map<String, Object>> newest = Maps.newHashMap();
            List<String> bssids = recognized.stream().map(row -> text(row, "bssid")).toList();
            for (Map<String, Object> row : rows(handle, "SELECT u.bssid, x.id AS latest_id, x.oui "
                    + "FROM UNNEST(:bssids) AS u(bssid) CROSS JOIN LATERAL ("
                    + "SELECT b.id, b.oui FROM dot11_bssids b WHERE b.bssid = u.bssid AND b.tap_uuid IN (<taps>) "
                    + "ORDER BY b.created_at DESC LIMIT 1) x",
                    none, request, window, query -> query.bindArray("bssids", String.class, bssids))) {
                newest.put(text(row, "bssid"), row);
            }

            List<Map<String, Object>> rows = new ArrayList<>();
            for (Map<String, Object> row : recognized) {
                Map<String, Object> merged = Maps.newHashMap(row);
                merged.putAll(newest.getOrDefault(text(row, "bssid"), Map.of()));
                rows.add(merged);
            }

            return Result.of(hits(handle, request, window, catalog, rows), request, window, null);
        }

        private List<SearchHitResponse> hits(Handle handle,
                                             Request request,
                                             SearchWindow window,
                                             Optional<BanditDefinitions> catalog,
                                             List<Map<String, Object>> rows) {
            SearchTerm term = request.term();

            Map<Long, String> ssids = Maps.newHashMap();
            Map<String, List<BanditDefinition>> devices = Maps.newHashMap();
            if (!rows.isEmpty()) {
                if (catalog.isPresent()) {
                    List<String> bssids = rows.stream().map(row -> text(row, "bssid")).toList();
                    for (Map<String, Object> row : rows(handle, "SELECT DISTINCT r.bssid, r.definition_id "
                            + "FROM dot11_device_recognitions r WHERE r.bssid = ANY(:bssids) "
                            + "AND r.tap_uuid IN (<taps>) AND r.last_seen >= :w_from AND r.first_seen <= :w_to "
                            + "ORDER BY r.bssid ASC, r.definition_id ASC LIMIT :devices",
                            new SearchConditions(term), request, window, query -> query
                                    .bindArray("bssids", String.class, bssids)
                                    .bind("devices", bssids.size() * DeviceRecognitions.MAX_DEVICES_OF_BSSID))) {
                        catalog.get().definition(text(row, "definition_id")).ifPresent(definition -> devices
                                .computeIfAbsent(text(row, "bssid"), bssid -> new ArrayList<>())
                                .add(definition));
                    }
                }

                List<Long> ids = rows.stream().filter(row -> row.get("latest_id") != null)
                        .map(row -> number(row, "latest_id")).toList();
                if (!ids.isEmpty()) {
                    limitTime(handle, request);

                    handle.createQuery("SELECT x.bssid_id, string_agg(x.ssid, ', ' ORDER BY x.ssid) AS ssids "
                                    + "FROM (SELECT d.bssid_id, d.ssid, "
                                    + "row_number() OVER (PARTITION BY d.bssid_id ORDER BY d.ssid) AS position FROM ("
                                    + "SELECT DISTINCT s.bssid_id, s.ssid FROM dot11_ssids s "
                                    + "WHERE s.bssid_id IN (<ids>)) d) x "
                                    + "WHERE x.position <= 5 GROUP BY x.bssid_id")
                            .bindList("ids", ids)
                            .mapToMap()
                            .forEach(row -> ssids.put(number(row, "bssid_id"), text(row, "ssids")));
                }
            }

            List<SearchHitResponse> hits = Lists.newArrayList();
            for (Map<String, Object> row : rows) {
                String bssid = text(row, "bssid");
                String advertised = row.get("latest_id") == null ? null : ssids.get(number(row, "latest_id"));

                List<String> recognizedAs = devices.getOrDefault(bssid, List.of()).stream()
                        .sorted(Comparator.comparing((BanditDefinition d) -> !named(d, term))
                                .thenComparing(d -> d.name().toLowerCase(Locale.ROOT))
                                .thenComparing(BanditDefinition::id))
                        .map(BanditDefinition::name)
                        .toList();
                String device = recognizedAs.isEmpty() ? null : String.join(", ", recognizedAs.subList(0,
                        Math.min(recognizedAs.size(), MAXIMUM_DEVICES_OF_HIT)))
                        + (recognizedAs.size() > MAXIMUM_DEVICES_OF_HIT
                                ? " and " + (recognizedAs.size() - MAXIMUM_DEVICES_OF_HIT) + " more" : "");

                hits.add(hit(
                        "DOT11_BSSID",
                        bssid,
                        advertised == null ? "BSSID" : "BSSID of " + advertised,
                        facts(term).add("Device", device).add("Vendor", row.get("oui")).build(),
                        time(row, "last_seen"),
                        term.is(SearchTerm.Kind.HASH) ? SCORE_EXACT
                                : addressed(term) ? score(term, bssid)
                                : score(term, recognizedAs.toArray(new String[0])),
                        link("DOT11_BSSID", "bssid", bssid)
                ));
            }

            return hits;
        }

    }

    private static class Networks extends SqlSearchSource {

        @Override
        public String id() {
            return "dot11_ssids";
        }

        @Override
        public String title() {
            return "WiFi Networks";
        }

        @Override
        public Tier tier() {
            return Tier.RECORDED;
        }

        @Override
        public boolean applies(SearchTerm term, SearchScope scope) {
            return recorded(scope) && term.isRecordedText();
        }

        @Override
        public Result search(Handle handle, Request request) {
            SearchTerm term = request.term();
            SearchWindow window = request.windowOr(SearchWindow.lastHours(SearchWindow.DEFAULT_SCAN_HOURS));
            SearchConditions conditions = new SearchConditions(term).contains("s.ssid");

            String sql = "SELECT s.ssid, count(DISTINCT s.bssid) AS bssids, max(s.created_at) AS last_seen "
                    + "FROM dot11_ssids s "
                    + "WHERE s.tap_uuid IN (<taps>) AND s.created_at >= :w_from AND s.created_at <= :w_to "
                    + "AND " + conditions.sql() + " "
                    + "GROUP BY s.ssid ORDER BY (lower(s.ssid) = :s_lower) DESC, last_seen DESC, s.ssid ASC "
                    + "LIMIT :limit OFFSET :offset";

            List<SearchHitResponse> hits = Lists.newArrayList();
            for (Map<String, Object> row : rows(handle, sql, conditions, request, window)) {
                String ssid = text(row, "ssid");

                hits.add(hit(
                        "DOT11_SSID",
                        ssid,
                        "Advertised by " + count(number(row, "bssids"), "BSSID", "BSSIDs"),
                        facts(term).build(),
                        time(row, "last_seen"),
                        score(term, ssid),
                        link("DOT11_BSSIDS_OF_SSID", "ssid", (String) row.get("ssid"))
                ));
            }

            return Result.of(hits, request, window, null);
        }

    }

    private static class Clients extends SqlSearchSource {

        @Override
        public String id() {
            return "dot11_clients";
        }

        @Override
        public String title() {
            return "WiFi Clients";
        }

        @Override
        public Tier tier() {
            return Tier.RECORDED;
        }

        @Override
        public boolean applies(SearchTerm term, SearchScope scope) {
            return recorded(scope) && term.isAnyOf(SearchTerm.Kind.MAC, SearchTerm.Kind.MAC_PREFIX);
        }

        @Override
        public Result search(Handle handle, Request request) {
            SearchTerm term = request.term();
            SearchWindow window = request.windowOr(term.is(SearchTerm.Kind.MAC)
                    ? SearchWindow.all() : SearchWindow.lastHours(SearchWindow.DEFAULT_SCAN_HOURS));

            SearchConditions disconnected = new SearchConditions(term).mac("c.client_mac");
            SearchConditions connected = new SearchConditions(term).mac("bc.client_mac");

            String newest = "SELECT :s_mac::text AS client_mac, max(x.seen) AS last_seen, max(x.bssid) AS bssid FROM ("
                    + "(SELECT l.seen, NULL::text AS bssid FROM taps t CROSS JOIN LATERAL ("
                    + "SELECT c.created_at AS seen FROM dot11_clients c WHERE c.tap_uuid = t.uuid "
                    + "AND c.client_mac = :s_mac ORDER BY c.created_at DESC LIMIT 1) l WHERE t.uuid IN (<taps>)) "
                    + "UNION ALL "
                    + "(SELECT b.created_at AS seen, b.bssid::text AS bssid FROM dot11_bssid_clients bc "
                    + "JOIN dot11_bssids b ON b.id = bc.bssid_id WHERE bc.client_mac = :s_mac "
                    + "AND b.tap_uuid IN (<taps>) ORDER BY bc.bssid_id DESC LIMIT 1)) x "
                    + "HAVING max(x.seen) IS NOT NULL OFFSET :offset";

            String sql = "SELECT x.client_mac, max(x.seen) AS last_seen, max(x.bssid) AS bssid FROM ("
                    + "SELECT c.client_mac, c.created_at AS seen, NULL::text AS bssid FROM dot11_clients c "
                    + "WHERE c.tap_uuid IN (<taps>) AND c.created_at >= :w_from AND c.created_at <= :w_to "
                    + "AND " + disconnected.sql() + " "
                    + "UNION ALL "
                    + "SELECT bc.client_mac, b.created_at AS seen, b.bssid::text AS bssid "
                    + "FROM dot11_bssid_clients bc JOIN dot11_bssids b ON b.id = bc.bssid_id "
                    + "WHERE b.tap_uuid IN (<taps>) AND b.created_at >= :w_from AND b.created_at <= :w_to "
                    + "AND " + connected.sql() + ") x "
                    + "GROUP BY x.client_mac ORDER BY last_seen DESC, x.client_mac ASC LIMIT :limit OFFSET :offset";

            List<SearchHitResponse> hits = Lists.newArrayList();
            // Over all data, only the newest sighting of the address is read, per tap and as a connected client.
            boolean overAllData = term.is(SearchTerm.Kind.MAC) && request.window() == null;

            for (Map<String, Object> row : rows(handle, overAllData ? newest : sql, disconnected, request, window)) {
                String mac = text(row, "client_mac");
                String bssid = text(row, "bssid");

                hits.add(hit(
                        "DOT11_CLIENT",
                        mac,
                        bssid == null ? "WiFi client, not seen connected" : "WiFi client",
                        facts(term).add("Connected to", bssid).build(),
                        time(row, "last_seen"),
                        score(term, mac),
                        link("DOT11_CLIENT", "mac", mac)
                ));
            }

            return Result.of(hits, request, window, null);
        }

    }

    private static class ProbeRequests extends SqlSearchSource {

        @Override
        public String id() {
            return "dot11_probe_requests";
        }

        @Override
        public String title() {
            return "Probe Requests";
        }

        @Override
        public Tier tier() {
            return Tier.RECORDED;
        }

        @Override
        public boolean applies(SearchTerm term, SearchScope scope) {
            return recorded(scope) && term.isRecordedText();
        }

        @Override
        public Result search(Handle handle, Request request) {
            SearchTerm term = request.term();
            SearchWindow window = request.windowOr(SearchWindow.lastHours(SearchWindow.DEFAULT_SCAN_HOURS));
            SearchConditions conditions = new SearchConditions(term).contains("pr.ssid");

            String sql = "SELECT pr.ssid, count(DISTINCT c.client_mac) AS clients, max(c.created_at) AS last_seen "
                    + "FROM dot11_client_probereq_ssids pr JOIN dot11_clients c ON c.id = pr.client_id "
                    + "WHERE c.tap_uuid IN (<taps>) AND c.created_at >= :w_from AND c.created_at <= :w_to "
                    + "AND " + conditions.sql() + " "
                    + "GROUP BY pr.ssid ORDER BY (lower(pr.ssid) = :s_lower) DESC, last_seen DESC, pr.ssid ASC "
                    + "LIMIT :limit OFFSET :offset";

            List<SearchHitResponse> hits = Lists.newArrayList();
            for (Map<String, Object> row : rows(handle, sql, conditions, request, window)) {
                String ssid = text(row, "ssid");

                hits.add(hit(
                        "DOT11_PROBE_REQUEST",
                        ssid,
                        "Requested by " + count(number(row, "clients"), "client", "clients"),
                        facts(term).build(),
                        time(row, "last_seen"),
                        score(term, ssid),
                        link("DOT11_CLIENTS_PROBING", "ssid", (String) row.get("ssid"))
                ));
            }

            return Result.of(hits, request, window, null);
        }

    }

}
