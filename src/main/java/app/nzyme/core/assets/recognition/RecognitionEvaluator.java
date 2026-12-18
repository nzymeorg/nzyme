package app.nzyme.core.assets.recognition;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.AssetMdnsServices;
import app.nzyme.core.assets.profile.AssetAttributeDimension;
import app.nzyme.core.assets.profile.AssetRole;
import app.nzyme.core.assets.recognition.db.RecognitionEvidenceEntry;
import app.nzyme.core.assets.recognition.db.RecognitionExclusionEntry;
import app.nzyme.core.assets.recognition.definitions.DeviceCategory;
import app.nzyme.core.assets.recognition.definitions.DeviceDefinition;
import app.nzyme.core.assets.recognition.definitions.DeviceDefinitions;
import app.nzyme.core.assets.recognition.definitions.Observable;
import app.nzyme.core.assets.routers.RouterEvidence;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

public class RecognitionEvaluator {

    private static final Logger LOG = LogManager.getLogger(RecognitionEvaluator.class);

    public static final int BATCH_SIZE = 100;
    private static final int CLAIM_MINUTES = 5;
    private static final int RECHECK_HOURS = 24;
    private static final int RECHECK_SPREAD_HOURS = 4;
    private static final int MAX_VALUES_PER_OBSERVABLE = 2000;
    private static final int MAX_MARKS_PER_RUN = 50_000;
    private static final long OVERRUN_MILLIS = 10_000;
    private static final int RETRY_FAILED_MINUTES = 60;

    public enum EndReason {
        EVIDENCE, DISABLED, EXCLUDED, MORE_SPECIFIC, DEFINITION_REMOVED, DEFINITIONS_UNAVAILABLE
    }

    private static final ObjectMapper OM = JsonMapper.builder().build();

    private static final Map<String, Observable> OBSERVABLE_OF_DIMENSION = new HashMap<>();

    static {
        for (Observable observable : Observable.values()) {
            if (observable.dimension() != null) {
                OBSERVABLE_OF_DIMENSION.put(observable.dimension().name(), observable);
            }
        }
    }

    private final NzymeNode nzyme;
    private final DeviceRecognition recognition;

    public RecognitionEvaluator(NzymeNode nzyme, DeviceRecognition recognition) {
        this.nzyme = nzyme;
        this.recognition = recognition;
    }

    // The mark is kept as the text the database gave: a Java timestamp would drop its microseconds.
    private record Claim(long id, String mac, @Nullable String dirtyAt) { }

    private record Asset(UUID uuid, String mac, DateTime lastSeen) { }

    private record Active(long id, String mac, String definitionId) { }

    public record Outcome(int evaluated, boolean moreDue) { }

    public Outcome runForTenant(UUID organizationId, UUID tenantId, DeviceDefinitions catalog, long deadlineMillis) {
        /*
         * Taken before anything the evaluation depends on is read. Assets are due again if all of their tenant
         * were marked after this time, so a change that this run did not see is not lost.
         */
        String started = nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT clock_timestamp()::text").mapTo(String.class).one());

        nzyme.getDatabase().useHandle(handle -> {
            takeMarks(handle, organizationId, tenantId);
            listAssets(handle, organizationId, tenantId);
        });

        RecognitionSettings.TenantSettings settings = recognition.settings().load(organizationId, tenantId);
        Map<RecognitionExclusionEntry, RecognitionExclusionMatcher> exclusions = new LinkedHashMap<>();
        nzyme.getDatabase().useHandle(handle ->
                recognition.exclusions().compile(handle, organizationId, tenantId, true).forEach((entry, matcher) -> {
                    if (matcher.effect() == RecognitionExclusionEffect.RECOGNITION) {
                        exclusions.put(entry, matcher);
                    }
                })
        );

        int evaluated = 0;
        while (true) {
            List<Claim> claims = nzyme.getDatabase().withHandle(handle -> claim(handle, organizationId, tenantId));
            if (claims.isEmpty()) {
                return new Outcome(evaluated, false);
            }

            try {
                evaluate(organizationId, tenantId, catalog, settings, exclusions, claims, started, deadlineMillis);
            } catch (Exception e) {
                LOG.warn("Could not evaluate <{}> assets of tenant [{}/{}] together. Evaluating them one by one.",
                        claims.size(), organizationId, tenantId, e);
                evaluateOneByOne(organizationId, tenantId, catalog, settings, exclusions, claims, started);
            }
            evaluated += claims.size();

            if (System.currentTimeMillis() >= deadlineMillis) {
                return new Outcome(evaluated, claims.size() == BATCH_SIZE);
            }
        }
    }

    private void evaluateOneByOne(UUID organizationId,
                                  UUID tenantId,
                                  DeviceDefinitions catalog,
                                  RecognitionSettings.TenantSettings settings,
                                  Map<RecognitionExclusionEntry, RecognitionExclusionMatcher> exclusions,
                                  List<Claim> claims,
                                  String started) {
        for (Claim claim : claims) {
            try {
                evaluate(organizationId, tenantId, catalog, settings, exclusions, List.of(claim), started, Long.MAX_VALUE);
            } catch (Exception e) {
                LOG.error("Could not evaluate asset [{}] of tenant [{}/{}]. Trying again in <{}> minutes.",
                        claim.mac(), organizationId, tenantId, RETRY_FAILED_MINUTES, e);

                nzyme.getDatabase().useHandle(handle ->
                        handle.createUpdate("UPDATE assets_recognition_state SET claimed_until = NULL, " +
                                        "evaluated_at = :started::timestamptz, " +
                                        "due_at = NOW() + make_interval(mins => :minutes) WHERE id = :id")
                                .bind("started", started)
                                .bind("minutes", RETRY_FAILED_MINUTES)
                                .bind("id", claim.id())
                                .execute()
                );
            }
        }
    }

    private void takeMarks(Handle handle, UUID organizationId, UUID tenantId) {
        handle.createUpdate("WITH taken AS (DELETE FROM assets_recognition_marks WHERE id IN (" +
                        "SELECT id FROM assets_recognition_marks WHERE organization_id = :organization_id " +
                        "AND tenant_id = :tenant_id ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED) RETURNING mac) " +
                        "UPDATE assets_recognition_state SET dirty_at = clock_timestamp(), " +
                        "due_at = LEAST(due_at, NOW()) WHERE id IN (SELECT s.id FROM assets_recognition_state AS s " +
                        "WHERE s.organization_id = :organization_id AND s.tenant_id = :tenant_id " +
                        "AND s.mac IN (SELECT mac FROM taken) ORDER BY s.mac FOR UPDATE)")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("limit", MAX_MARKS_PER_RUN)
                .execute();
    }

    private void listAssets(Handle handle, UUID organizationId, UUID tenantId) {
        handle.createUpdate("INSERT INTO assets_recognition_state(organization_id, tenant_id, mac, due_at, created_at) " +
                        "SELECT a.organization_id, a.tenant_id, a.mac, NOW(), NOW() FROM assets AS a " +
                        "WHERE a.organization_id = :organization_id AND a.tenant_id = :tenant_id " +
                        "AND NOT EXISTS (SELECT 1 FROM assets_recognition_state AS s " +
                        "WHERE s.organization_id = a.organization_id AND s.tenant_id = a.tenant_id AND s.mac = a.mac) " +
                        "ORDER BY a.mac ON CONFLICT (organization_id, tenant_id, mac) DO NOTHING")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .execute();
    }

    private static final String CLAIM = "UPDATE assets_recognition_state " +
            "SET claimed_until = NOW() + make_interval(mins => :claim_minutes) WHERE id IN (" +
            "SELECT s.id FROM assets_recognition_state AS s WHERE s.organization_id = :organization_id " +
            "AND s.tenant_id = :tenant_id AND <due> AND (s.claimed_until IS NULL OR s.claimed_until < NOW()) " +
            "ORDER BY <order> ASC LIMIT :limit FOR UPDATE SKIP LOCKED) RETURNING id, mac, dirty_at::text AS dirty_at";

    private List<Claim> claim(Handle handle, UUID organizationId, UUID tenantId) {
        List<Claim> claims = new ArrayList<>(handle.createQuery(CLAIM)
                .define("due", "s.due_at <= NOW()")
                .define("order", "s.due_at")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("claim_minutes", CLAIM_MINUTES)
                .bind("limit", BATCH_SIZE)
                .map((rs, ctx) -> new Claim(rs.getLong("id"), rs.getString("mac"), rs.getString("dirty_at")))
                .list());

        if (claims.size() < BATCH_SIZE) {
            claims.addAll(handle.createQuery(CLAIM)
                    .define("due", "s.evaluated_at < (SELECT m.all_due_since FROM assets_recognition_tenants AS m " +
                            "WHERE m.organization_id = :organization_id AND m.tenant_id = :tenant_id)")
                    .define("order", "s.evaluated_at")
                    .bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .bind("claim_minutes", CLAIM_MINUTES)
                    .bind("limit", BATCH_SIZE - claims.size())
                    .map((rs, ctx) -> new Claim(rs.getLong("id"), rs.getString("mac"), rs.getString("dirty_at")))
                    .list());
        }

        return claims;
    }

    private void evaluate(UUID organizationId,
                          UUID tenantId,
                          DeviceDefinitions catalog,
                          RecognitionSettings.TenantSettings settings,
                          Map<RecognitionExclusionEntry, RecognitionExclusionMatcher> exclusions,
                          List<Claim> claims,
                          String started,
                          long deadlineMillis) {
        List<String> macs = new ArrayList<>();
        for (Claim claim : claims) {
            macs.add(claim.mac());
        }

        Computed computed = compute(organizationId, tenantId, catalog, settings, exclusions, macs,
                deadlineMillis == Long.MAX_VALUE ? Long.MAX_VALUE : deadlineMillis + OVERRUN_MILLIS);

        List<String> evaluated = new ArrayList<>();
        for (String mac : macs) {
            if (!computed.skipped().contains(mac)) {
                evaluated.add(mac);
            }
        }

        nzyme.getDatabase().useHandle(handle -> handle.useTransaction(tx -> {
            if (!evaluated.isEmpty()) {
                write(tx, organizationId, tenantId, catalog, settings, evaluated, computed.results());
            }
            recognition.exclusions().recordMatches(tx, computed.exclusionMatches());
            finish(tx, catalog.version(), claims, computed, started);
        }));
    }

    record Computed(Map<String, RecognitionEngine.Result> results, Map<Long, Long> exclusionMatches,
                    Set<String> forwarding, Set<String> skipped) { }

    Computed compute(UUID organizationId,
                     UUID tenantId,
                     DeviceDefinitions catalog,
                     RecognitionSettings.TenantSettings settings,
                     Map<RecognitionExclusionEntry, RecognitionExclusionMatcher> exclusions,
                     List<String> macs,
                     long stopAtMillis) {
        boolean needsNetworks = false;
        for (RecognitionExclusionMatcher matcher : exclusions.values()) {
            needsNetworks |= matcher.needsAddresses();
        }
        boolean loadNetworks = needsNetworks;

        Map<String, AssetEvidence> evidence = new HashMap<>();
        Map<String, DeviceRecognition.AssetNetwork> networks = new HashMap<>();
        nzyme.getDatabase().useHandle(handle -> {
            for (Asset asset : assets(handle, organizationId, tenantId, macs)) {
                evidence.put(asset.mac(), new AssetEvidence(asset.mac(), asset.lastSeen()));
            }

            readEvidence(handle, organizationId, tenantId, catalog, evidence);

            if (loadNetworks) {
                networks.putAll(recognition.networksOf(handle, organizationId, tenantId, evidence.keySet()));
            }
        });

        Map<String, RecognitionEngine.Result> results = new HashMap<>();
        Map<Long, Long> exclusionMatches = new HashMap<>();
        Set<String> forwarding = new HashSet<>();
        Set<String> skipped = new HashSet<>();
        for (AssetEvidence asset : evidence.values()) {
            if (System.currentTimeMillis() >= stopAtMillis) {
                skipped.add(asset.mac());
                continue;
            }

            if (asset.forwards()) {
                forwarding.add(asset.mac());
            }

            DeviceRecognition.AssetNetwork network = networks.getOrDefault(asset.mac(), DeviceRecognition.AssetNetwork.NONE);

            results.put(asset.mac(), RecognitionEngine.evaluate(catalog, asset, settings::recognized, definition -> {
                List<String> ancestors = new ArrayList<>();
                for (DeviceDefinition ancestor : catalog.ancestors(definition.id())) {
                    ancestors.add(ancestor.id());
                }

                for (Map.Entry<RecognitionExclusionEntry, RecognitionExclusionMatcher> exclusion : exclusions.entrySet()) {
                    if (exclusion.getValue().appliesTo(definition.id(), definition.categoryId(), ancestors)
                            && exclusion.getValue().matchesAsset(asset.mac(), network.addresses(), network.segments())) {
                        exclusionMatches.merge(exclusion.getKey().id(), 1L, Long::sum);
                        return true;
                    }
                }

                return false;
            }));
        }

        return new Computed(results, exclusionMatches, forwarding, skipped);
    }

    /*
     * The MAC addresses of a batch are passed as one value here and below. As a list of a hundred parameters, the
     * statements got a plan after a few runs that read all assets of the tenant for every batch.
     */
    private List<Asset> assets(Handle handle, UUID organizationId, UUID tenantId, List<String> macs) {
        return handle.createQuery("SELECT uuid, mac, last_seen FROM assets WHERE organization_id = :organization_id " +
                        "AND tenant_id = :tenant_id AND mac = ANY(string_to_array(:macs, ','))")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("macs", String.join(",", macs))
                .map((rs, ctx) -> new Asset(UUID.fromString(rs.getString("uuid")), rs.getString("mac"),
                        new DateTime(rs.getTimestamp("last_seen"))))
                .list();
    }

    private void readEvidence(Handle handle, UUID organizationId, UUID tenantId, DeviceDefinitions catalog,
                              Map<String, AssetEvidence> evidence) {
        if (evidence.isEmpty()) {
            return;
        }

        for (AssetEvidence asset : evidence.values()) {
            asset.add(Observable.MAC_PREFIX, asset.mac(), null);
            nzyme.getOuiService().lookup(asset.mac()).ifPresent(vendor -> asset.add(Observable.OUI_VENDOR, vendor, null));
        }

        Set<String> dimensions = new TreeSet<>(catalog.dimensions());
        dimensions.add(AssetAttributeDimension.TCP_FINGERPRINT.name());
        dimensions.add(AssetAttributeDimension.TCP_FINGERPRINT_FORWARDED.name());
        dimensions.add(AssetAttributeDimension.ROLE.name());

        int maxWindow = RouterEvidence.WINDOW_DAYS;
        for (DeviceDefinition definition : catalog.definitions()) {
            maxWindow = Math.max(maxWindow, definition.evidenceWindowDays());
        }

        List<String> macs = new ArrayList<>(evidence.keySet());

        handle.createQuery("SELECT mac, dimension, value, last_seen, count FROM (" +
                        "SELECT at.mac, at.dimension, at.value, at.last_seen, at.count, ROW_NUMBER() OVER (" +
                        "PARTITION BY at.mac, at.dimension ORDER BY at.last_seen DESC, at.value ASC) AS n " +
                        "FROM assets_attributes AS at " +
                        "JOIN assets AS a ON a.organization_id = at.organization_id AND a.tenant_id = at.tenant_id " +
                        "AND a.mac = at.mac WHERE at.organization_id = :organization_id AND at.tenant_id = :tenant_id " +
                        "AND at.mac = ANY(string_to_array(:macs, ',')) AND a.mac = ANY(string_to_array(:macs, ',')) AND at.dimension IN (<dimensions>) " +
                        "AND at.last_seen >= a.last_seen - make_interval(days => :max_window)) AS v " +
                        "WHERE n <= :max_values ORDER BY mac, dimension, n")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("macs", String.join(",", macs))
                .bindList("dimensions", new ArrayList<>(dimensions))
                .bind("max_window", maxWindow)
                .bind("max_values", MAX_VALUES_PER_OBSERVABLE)
                .map((rs, ctx) -> new Object[]{rs.getString("mac"), rs.getString("dimension"), rs.getString("value"),
                        new DateTime(rs.getTimestamp("last_seen")), rs.getLong("count")})
                .forEach(row -> {
                    AssetEvidence asset = evidence.get((String) row[0]);
                    String dimension = (String) row[1];
                    DateTime lastSeen = (DateTime) row[3];

                    if (asset.seenWithin(lastSeen, RouterEvidence.WINDOW_DAYS)) {
                        if (dimension.equals(AssetAttributeDimension.TCP_FINGERPRINT.name())) {
                            asset.nativeSessions((long) row[4]);
                        } else if (dimension.equals(AssetAttributeDimension.TCP_FINGERPRINT_FORWARDED.name())) {
                            asset.forwardedSessions((long) row[4]);
                        } else if (dimension.equals(AssetAttributeDimension.ROLE.name())
                                && AssetRole.GATEWAY.name().equals(row[2])) {
                            asset.gatewaySessions((long) row[4]);
                        }
                    }

                    Observable observable = OBSERVABLE_OF_DIMENSION.get(dimension);
                    if (observable != null) {
                        asset.add(observable, (String) row[2], lastSeen);
                    }
                });

        handle.createQuery("SELECT a.mac, COUNT(DISTINCT i.address) AS unclaimed FROM assets AS a " +
                        "JOIN assets_ip_addresses AS i ON i.asset_id = a.id " +
                        "WHERE a.organization_id = :organization_id AND a.tenant_id = :tenant_id " +
                        "AND a.mac = ANY(string_to_array(:macs, ',')) " +
                        "AND " + RouterEvidence.unclaimedAddress("i", "a") + "GROUP BY a.mac")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("macs", String.join(",", macs))
                .map((rs, ctx) -> Map.entry(rs.getString("mac"), rs.getLong("unclaimed")))
                .forEach(row -> evidence.get(row.getKey()).unclaimedAddresses(row.getValue()));

        handle.createQuery("SELECT mac, hostname, last_seen FROM (SELECT a.mac, h.hostname, " +
                        "MAX(h.last_seen) AS last_seen, ROW_NUMBER() OVER (PARTITION BY a.mac " +
                        "ORDER BY MAX(h.last_seen) DESC, h.hostname ASC) AS n FROM assets AS a " +
                        "JOIN assets_hostnames AS h ON h.asset_id = a.id " +
                        "WHERE a.organization_id = :organization_id AND a.tenant_id = :tenant_id " +
                        "AND a.mac = ANY(string_to_array(:macs, ',')) GROUP BY a.mac, h.hostname) AS v " +
                        "WHERE n <= :max_values ORDER BY mac, n")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("macs", String.join(",", macs))
                .bind("max_values", MAX_VALUES_PER_OBSERVABLE)
                .map((rs, ctx) -> new Object[]{rs.getString("mac"), rs.getString("hostname"),
                        new DateTime(rs.getTimestamp("last_seen"))})
                .forEach(row -> evidence.get((String) row[0]).add(Observable.HOSTNAME, (String) row[1], (DateTime) row[2]));

        if (!catalog.uses(Observable.MDNS_INSTANCE) && !catalog.uses(Observable.MDNS_TXT)
                && !catalog.uses(Observable.MDNS_HOST)) {
            return;
        }

        Set<String> hosts = new HashSet<>();
        handle.createQuery("SELECT mac, service_type, instance, host, txt, last_seen FROM (" +
                        "SELECT s.mac, s.service_type, s.instance, s.host, s.txt::text AS txt, s.last_seen, " +
                        "ROW_NUMBER() OVER (PARTITION BY s.mac ORDER BY s.last_seen DESC, s.id ASC) AS n " +
                        "FROM assets_mdns_services AS s " +
                        "JOIN assets AS a ON a.organization_id = s.organization_id AND a.tenant_id = s.tenant_id " +
                        "AND a.mac = s.mac WHERE s.organization_id = :organization_id AND s.tenant_id = :tenant_id " +
                        "AND s.mac = ANY(string_to_array(:macs, ',')) AND a.mac = ANY(string_to_array(:macs, ',')) AND s.instance <> '' " +
                        "AND s.last_seen >= a.last_seen - make_interval(days => :max_window)) AS v " +
                        "WHERE n <= :max_instances ORDER BY mac, n")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("macs", String.join(",", macs))
                .bind("max_window", maxWindow)
                .bind("max_instances", AssetMdnsServices.MAX_SERVICES_PER_ASSET)
                .map((rs, ctx) -> new Object[]{rs.getString("mac"), rs.getString("service_type"),
                        rs.getString("instance"), rs.getString("txt"), new DateTime(rs.getTimestamp("last_seen")),
                        rs.getString("host")})
                .forEach(row -> {
                    AssetEvidence asset = evidence.get((String) row[0]);
                    DateTime lastSeen = (DateTime) row[4];

                    asset.add(Observable.MDNS_INSTANCE, row[2] + "." + row[1], lastSeen);

                    String host = (String) row[5];
                    if (host != null && hosts.add(row[0] + "|" + host.toLowerCase(Locale.ROOT))) {
                        asset.add(Observable.MDNS_HOST, host, lastSeen);
                    }

                    List<String> txt = AssetMdnsServices.txt((String) row[3]);
                    if (txt != null) {
                        for (String string : txt) {
                            asset.add(Observable.MDNS_TXT, string, lastSeen);
                        }
                    }
                });
    }

    private void write(Handle handle,
                       UUID organizationId,
                       UUID tenantId,
                       DeviceDefinitions catalog,
                       RecognitionSettings.TenantSettings settings,
                       List<String> macs,
                       Map<String, RecognitionEngine.Result> results) {
        List<Active> active = handle.createQuery("SELECT id, mac, definition_id FROM assets_recognitions " +
                        "WHERE organization_id = :organization_id AND tenant_id = :tenant_id AND mac = ANY(string_to_array(:macs, ',')) " +
                        "AND ended_at IS NULL ORDER BY id FOR UPDATE")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("macs", String.join(",", macs))
                .map((rs, ctx) -> new Active(rs.getLong("id"), rs.getString("mac"), rs.getString("definition_id")))
                .list();

        PreparedBatch end = handle.prepareBatch("UPDATE assets_recognitions SET ended_at = NOW(), " +
                "end_reason = :reason WHERE id = :id");
        TreeMap<String, Object[]> ended = new TreeMap<>();
        for (Active row : active) {
            RecognitionEngine.Result result = results.get(row.mac());
            boolean stillMatches = false;
            if (result != null) {
                for (RecognitionEngine.Match match : result.matches()) {
                    stillMatches |= match.definition().id().equals(row.definitionId());
                }
            }

            if (!stillMatches) {
                EndReason reason = endReason(catalog, settings, result, row.definitionId());
                end.bind("id", row.id())
                        .bind("reason", reason.name())
                        .add();
                ended.put(row.mac() + "|" + row.definitionId(), new Object[]{row.mac(), row.definitionId(), reason});
            }
        }
        if (end.size() > 0) {
            end.execute();
        }

        for (Object[] row : ended.values()) {
            recognition.vampireFindings().end(handle, organizationId, tenantId, (String) row[0], (String) row[1],
                    (EndReason) row[2]);
        }

        // Sorted by the key of the unique index, like every other writer of these rows.
        TreeMap<String, Object[]> upserts = new TreeMap<>();
        for (Map.Entry<String, RecognitionEngine.Result> result : results.entrySet()) {
            for (RecognitionEngine.Match match : result.getValue().matches()) {
                upserts.put(result.getKey() + "|" + match.definition().id(), new Object[]{result.getKey(), match});
            }
        }

        if (upserts.isEmpty()) {
            return;
        }

        PreparedBatch upsert = handle.prepareBatch("INSERT INTO assets_recognitions(uuid, organization_id, tenant_id, " +
                "mac, definition_id, definition_name, category_id, category_name, vendor, ancestor_ids, " +
                "ancestor_names, vampire, conflicting, score, threshold, evidence, definitions_version, " +
                "first_recognized_at, last_confirmed_at) VALUES(:uuid, :organization_id, :tenant_id, :mac, " +
                ":definition_id, :definition_name, :category_id, :category_name, :vendor, :ancestor_ids::jsonb, " +
                ":ancestor_names::jsonb, :vampire, :conflicting, :score, :threshold, :evidence::jsonb, " +
                ":definitions_version, NOW(), NOW()) " +
                "ON CONFLICT (organization_id, tenant_id, mac, definition_id) WHERE ended_at IS NULL DO UPDATE SET " +
                "definition_name = EXCLUDED.definition_name, category_id = EXCLUDED.category_id, " +
                "category_name = EXCLUDED.category_name, vendor = EXCLUDED.vendor, " +
                "ancestor_ids = EXCLUDED.ancestor_ids, ancestor_names = EXCLUDED.ancestor_names, " +
                "vampire = EXCLUDED.vampire, conflicting = EXCLUDED.conflicting, score = EXCLUDED.score, " +
                "threshold = EXCLUDED.threshold, evidence = EXCLUDED.evidence, " +
                "definitions_version = EXCLUDED.definitions_version, last_confirmed_at = NOW() " +
                "WHERE assets_recognitions.last_confirmed_at < NOW() - interval '1 hour' " +
                "OR assets_recognitions.definitions_version IS DISTINCT FROM EXCLUDED.definitions_version " +
                "OR assets_recognitions.score IS DISTINCT FROM EXCLUDED.score " +
                "OR assets_recognitions.conflicting IS DISTINCT FROM EXCLUDED.conflicting " +
                "OR assets_recognitions.vampire IS DISTINCT FROM EXCLUDED.vampire " +
                "OR (SELECT jsonb_agg(e - 'last_seen') FROM jsonb_array_elements(assets_recognitions.evidence) AS e) " +
                "IS DISTINCT FROM (SELECT jsonb_agg(e - 'last_seen') FROM jsonb_array_elements(EXCLUDED.evidence) AS e)");

        for (Object[] row : upserts.values()) {
            RecognitionEngine.Match match = (RecognitionEngine.Match) row[1];
            DeviceDefinition definition = match.definition();

            List<String> ancestorIds = new ArrayList<>();
            List<String> ancestorNames = new ArrayList<>();
            for (DeviceDefinition ancestor : catalog.ancestors(definition.id())) {
                ancestorIds.add(ancestor.id());
                ancestorNames.add(ancestor.name());
            }

            upsert.bind("uuid", UUID.randomUUID())
                    .bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .bind("mac", (String) row[0])
                    .bind("definition_id", definition.id())
                    .bind("definition_name", definition.name())
                    .bind("category_id", definition.categoryId())
                    .bind("category_name", catalog.category(definition.categoryId())
                            .map(DeviceCategory::name).orElse(definition.categoryId()))
                    .bind("vendor", definition.vendor())
                    .bind("ancestor_ids", OM.writeValueAsString(ancestorIds))
                    .bind("ancestor_names", OM.writeValueAsString(ancestorNames))
                    .bind("vampire", definition.vampire())
                    .bind("conflicting", match.conflicting())
                    .bind("score", match.score())
                    .bind("threshold", definition.threshold())
                    .bind("evidence", OM.writeValueAsString(evidence(match)))
                    .bind("definitions_version", catalog.version())
                    .add();
        }

        upsert.execute();

        for (Object[] row : upserts.values()) {
            RecognitionEngine.Match match = (RecognitionEngine.Match) row[1];
            if (match.definition().vampire()) {
                recognition.vampireFindings().confirm(handle, organizationId, tenantId, (String) row[0],
                        match.definition(), catalog.category(match.definition().categoryId())
                                .map(DeviceCategory::name).orElse(match.definition().categoryId()),
                        match.score(), OM.writeValueAsString(evidence(match)));
            }
        }
    }

    private static List<RecognitionEvidenceEntry> evidence(RecognitionEngine.Match match) {
        List<RecognitionEvidenceEntry> result = new ArrayList<>();
        for (RecognitionEngine.Hit hit : match.hits()) {
            result.add(new RecognitionEvidenceEntry(
                    hit.indicator().id(),
                    hit.indicator().observable().key(),
                    hit.value().replace("\0", ""),
                    hit.indicator().weight(),
                    hit.lastSeen() == null ? null : hit.lastSeen().withZone(DateTimeZone.UTC).toString(),
                    hit.indicator().description()
            ));
        }

        return result;
    }

    private static EndReason endReason(DeviceDefinitions catalog,
                                       RecognitionSettings.TenantSettings settings,
                                       @Nullable RecognitionEngine.Result result,
                                       String definitionId) {
        Optional<DeviceDefinition> definition = catalog.definition(definitionId);
        if (definition.isEmpty()) {
            return EndReason.DEFINITION_REMOVED;
        }

        if (!settings.recognized(definition.get())) {
            return EndReason.DISABLED;
        }

        if (result != null && result.excluded().contains(definitionId)) {
            return EndReason.EXCLUDED;
        }

        if (result != null && result.superseded().contains(definitionId)) {
            return EndReason.MORE_SPECIFIC;
        }

        return EndReason.EVIDENCE;
    }

    // An asset that got new evidence while it was evaluated stays due: its mark is no longer the claimed one.
    private void finish(Handle handle, long version, List<Claim> claims, Computed computed, String started) {
        PreparedBatch done = handle.prepareBatch("UPDATE assets_recognition_state SET " +
                "evaluated_at = :started::timestamptz, definitions_version = :version, claimed_until = NULL, " +
                "forwards = :forwards, " +
                "due_at = CASE WHEN dirty_at IS NOT DISTINCT FROM :dirty_at::timestamptz THEN NOW() + " +
                "make_interval(hours => :recheck_hours) + random() * make_interval(hours => :spread_hours) " +
                "ELSE NOW() END, " +
                "dirty_at = CASE WHEN dirty_at IS NOT DISTINCT FROM :dirty_at::timestamptz THEN NULL ELSE dirty_at END " +
                "WHERE id = :id");
        PreparedBatch later = handle.prepareBatch("UPDATE assets_recognition_state SET claimed_until = NULL " +
                "WHERE id = :id");
        PreparedBatch gone = handle.prepareBatch("DELETE FROM assets_recognition_state WHERE id = :id");

        List<Claim> sorted = new ArrayList<>(claims);
        sorted.sort(Comparator.comparing(Claim::mac));
        for (Claim claim : sorted) {
            if (computed.skipped().contains(claim.mac())) {
                later.bind("id", claim.id()).add();
            } else if (computed.results().containsKey(claim.mac())) {
                done.bind("id", claim.id())
                        .bind("started", started)
                        .bind("version", version)
                        .bind("forwards", computed.forwarding().contains(claim.mac()))
                        .bind("dirty_at", claim.dirtyAt())
                        .bind("recheck_hours", RECHECK_HOURS)
                        .bind("spread_hours", RECHECK_SPREAD_HOURS)
                        .add();
            } else {
                gone.bind("id", claim.id()).add();
            }
        }

        if (done.size() > 0) {
            done.execute();
        }
        if (later.size() > 0) {
            later.execute();
        }
        if (gone.size() > 0) {
            gone.execute();
        }
    }

    // Recognitions end in batches, each with the findings that belong to it, so that the two never say
    // different things.
    public int endAll(int limit) {
        return nzyme.getDatabase().inTransaction(handle -> {
            record Ended(UUID organizationId, UUID tenantId, String mac, String definitionId, boolean vampire) { }

            List<Ended> ended = handle.createQuery("UPDATE assets_recognitions SET ended_at = NOW(), " +
                            "end_reason = :reason WHERE id IN (SELECT id FROM assets_recognitions " +
                            "WHERE ended_at IS NULL ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED) " +
                            "RETURNING organization_id, tenant_id, mac, definition_id, vampire")
                    .bind("reason", EndReason.DEFINITIONS_UNAVAILABLE.name())
                    .bind("limit", limit)
                    .map((rs, ctx) -> new Ended(UUID.fromString(rs.getString("organization_id")),
                            UUID.fromString(rs.getString("tenant_id")), rs.getString("mac"),
                            rs.getString("definition_id"), rs.getBoolean("vampire")))
                    .list();

            ended.stream()
                    .filter(Ended::vampire)
                    .sorted(Comparator.comparing((Ended e) -> e.organizationId().toString())
                            .thenComparing(e -> e.tenantId().toString())
                            .thenComparing(Ended::mac)
                            .thenComparing(Ended::definitionId))
                    .forEach(e -> recognition.vampireFindings().end(handle, e.organizationId(), e.tenantId(),
                            e.mac(), e.definitionId(), EndReason.DEFINITIONS_UNAVAILABLE));

            return ended.size();
        });
    }

}
