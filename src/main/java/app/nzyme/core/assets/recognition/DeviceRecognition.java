package app.nzyme.core.assets.recognition;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.profile.AssetAttributeDimension;
import app.nzyme.core.assets.recognition.db.RecognitionEntry;
import app.nzyme.core.assets.recognition.db.RecognitionEvidenceEntry;
import app.nzyme.core.assets.recognition.db.RecognitionExclusionEntry;
import app.nzyme.core.assets.recognition.definitions.DeviceDefinitions;
import app.nzyme.core.assets.recognition.definitions.Observable;
import app.nzyme.core.connect.ConnectDataset;
import app.nzyme.core.connect.ConnectRegistryKeys;
import app.nzyme.core.ethernet.segmentation.MembershipResolver;
import app.nzyme.core.ethernet.segmentation.Segment;
import app.nzyme.core.util.Tools;
import com.google.common.net.InetAddresses;
import com.google.common.util.concurrent.ThreadFactoryBuilder;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.Query;
import org.jdbi.v3.core.statement.StatementContext;
import org.joda.time.DateTime;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetAddress;
import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class DeviceRecognition {

    private static final Logger LOG = LogManager.getLogger(DeviceRecognition.class);

    public static final String CONNECT_DATA_ID = "devices";

    public static final int ADDRESS_MAX_AGE_DAYS = 7;
    public static final int MAX_ADDRESSES_PER_ASSET = 256;
    public static final int MAX_LISTED_RECOGNITIONS = 100;
    public static final String LISTED_ORDER = "vampire DESC, category_name, definition_name";
    public static final int MAX_LISTED_VAMPIRES = 500;

    private static final Set<String> TRIGGER_DIMENSIONS = Set.of(
            AssetAttributeDimension.TCP_STACK.name(), AssetAttributeDimension.DHCP_VENDOR_CLASS.name(),
            AssetAttributeDimension.DHCP_PARAMETER_REQUEST_LIST.name(), AssetAttributeDimension.DHCP_FINGERPRINT.name(),
            AssetAttributeDimension.DHCP6_FINGERPRINT.name(), AssetAttributeDimension.JA4.name(),
            AssetAttributeDimension.NTP_CLIENT_VERSION.name(), AssetAttributeDimension.ROLE.name(),
            AssetAttributeDimension.WATCHED_DOMAIN.name(), AssetAttributeDimension.SSH_CLIENT_SOFTWARE.name(),
            AssetAttributeDimension.SSH_SERVER_SOFTWARE.name(), AssetAttributeDimension.RTSP_SERVER.name(),
            AssetAttributeDimension.TLS_CERTIFICATE_SUBJECT.name(), AssetAttributeDimension.MDNS_SERVICE.name()
    );

    private static final String APPLIED_VERSION_KEY = "assets_recognition_definitions_version";
    public static final long WITHDRAWN_VERSION = -1;

    private static final ObjectMapper OM = JsonMapper.builder().build();

    // Static because the report handlers have no node at hand.
    private static volatile boolean marking = false;
    private static volatile boolean markingMdns = false;

    private final NzymeNode nzyme;
    private final ConnectDataset dataset;
    private final ScheduledExecutorService refresher;
    private final RecognitionSettings settings;
    private final RecognitionExclusions exclusions;
    private final VampireFindings vampireFindings;

    @Nullable
    private volatile DeviceDefinitions catalog = null;
    @Nullable
    private volatile DateTime loadedAt = null;

    @Nullable
    private volatile DateTime lastRunAt = null;

    private volatile long lastLoadedVersion = 0;
    private volatile String lastLoadedLevel = null;

    public DeviceRecognition(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.settings = new RecognitionSettings(nzyme);
        this.exclusions = new RecognitionExclusions(nzyme, this);
        this.vampireFindings = new VampireFindings(nzyme, this);

        this.dataset = ConnectDataset.create(nzyme, "device-definitions", List.of("data", "devices", "definitions"),
                false, new ConnectDataset.Consumer() {
                    @Override
                    public void load(Path file) throws Exception {
                        DeviceDefinitions loaded = DeviceDefinitions.load(file);
                        if (loaded.skippedDefinitions() > 0) {
                            LOG.warn("<{}> device definitions of version [{}] could not be used by this node.",
                                    loaded.skippedDefinitions(), loaded.version());
                        }

                        // Without definitions the results stay as they are: an emptied file must not end them.
                        boolean usable = loaded.version() > 0;
                        catalog = usable ? loaded : null;
                        loadedAt = usable ? DateTime.now() : null;
                        marking = usable;
                        markingMdns = usable && (loaded.uses(Observable.MDNS_SERVICE)
                                || loaded.uses(Observable.MDNS_INSTANCE) || loaded.uses(Observable.MDNS_TXT)
                                || loaded.uses(Observable.MDNS_HOST));

                        if (usable) {
                            // The same version with other definitions is another level of the cluster. Nothing
                            // else tells that every asset has to be looked at again.
                            if (loaded.version() == lastLoadedVersion && !Objects.equals(loaded.level(), lastLoadedLevel)) {
                                LOG.info("Device definitions of version [{}] changed from level [{}] to [{}]. " +
                                        "Evaluating all assets again.", loaded.version(), lastLoadedLevel, loaded.level());
                                try {
                                    markAllDueEverywhere();
                                } catch (Exception e) {
                                    LOG.error("Could not mark all assets for another evaluation.", e);
                                }
                            }

                            lastLoadedVersion = loaded.version();
                            lastLoadedLevel = loaded.level();
                        }
                    }

                    @Override
                    public void unload() {
                        catalog = null;
                        loadedAt = null;
                        marking = false;
                        markingMdns = false;
                    }
                });

        nzyme.getRegistryChangeMonitor()
                .onChange("core", ConnectRegistryKeys.CONNECT_API_KEY.key(), this::reload);
        nzyme.getRegistryChangeMonitor()
                .onChange("core", ConnectRegistryKeys.CONNECT_ENABLED.key(), this::reload);
        nzyme.getRegistryChangeMonitor()
                .onChange("core", ConnectRegistryKeys.PROVIDED_SERVICES.key(), this::reload);

        this.refresher = Executors.newSingleThreadScheduledExecutor(
                new ThreadFactoryBuilder()
                        .setDaemon(true)
                        .setNameFormat("device-definitions-refresher-%d")
                        .build()
        );
        refresher.scheduleAtFixedRate(this::reload, 1, 1, TimeUnit.HOURS);
    }

    public synchronized void initialize() {
        if (!nzyme.getConnect().isEnabled()) {
            dataset.delete();
            return;
        }

        if (dataset.loadFromDisk()) {
            refresher.execute(this::reload);
        } else {
            reload();
        }
    }

    private synchronized void reload() {
        try {
            if (!nzyme.getConnect().isEnabled()) {
                dataset.delete();
                return;
            }

            dataset.refresh();
        } catch (Throwable e) {
            // Also an Error: the hourly task would not run again after one.
            LOG.error("Could not reload device definitions.", e);
        }
    }

    public Optional<DeviceDefinitions> catalog() {
        return Optional.ofNullable(catalog);
    }

    public Optional<DateTime> loadedAt() {
        return Optional.ofNullable(loadedAt);
    }

    public RecognitionSettings settings() {
        return settings;
    }

    public RecognitionExclusions exclusions() {
        return exclusions;
    }

    public VampireFindings vampireFindings() {
        return vampireFindings;
    }

    public List<String> watchedDomainsOf(@Nullable String name) {
        DeviceDefinitions c = catalog;
        return c == null ? List.of() : c.watchedDomainsOf(name);
    }

    public boolean definitionsWithdrawn() {
        if (catalog != null) {
            return false;
        }

        if (!nzyme.getConnect().isEnabled()) {
            return true;
        }

        Optional<String> provided = nzyme.getDatabaseCoreRegistry().getValue(ConnectRegistryKeys.PROVIDED_SERVICES.key());
        if (provided.isEmpty()) {
            return false;
        }

        try {
            // The ID carries the level of the cluster, like devices_mission.
            return OM.readValue(provided.get(), new TypeReference<List<String>>() { }).stream()
                    .noneMatch(id -> id.equals(CONNECT_DATA_ID) || id.startsWith(CONNECT_DATA_ID + "_"));
        } catch (Exception e) {
            return false;
        }
    }

    public long appliedVersion() {
        try {
            long applied = nzyme.getDatabaseCoreRegistry().getValue(APPLIED_VERSION_KEY).map(Long::parseLong).orElse(0L);

            // A version from the future would keep every real one from being applied.
            return applied > DeviceDefinitions.latestPossibleVersion() ? 0 : applied;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public void setAppliedVersion(long version) {
        nzyme.getDatabaseCoreRegistry().setValue(APPLIED_VERSION_KEY, String.valueOf(version));
    }

    public static boolean isMarking() {
        return marking;
    }

    public static boolean isMarkingMdns() {
        return markingMdns;
    }

    public static Set<String> candidates(Handle handle, UUID organizationId, UUID tenantId,
                                         Collection<Object[]> attributes) {
        if (!marking) {
            return Set.of();
        }

        List<Map<String, String>> keys = new ArrayList<>();
        for (Object[] a : attributes) {
            String mac = (String) a[0];
            String value = (String) a[2];
            if (TRIGGER_DIMENSIONS.contains((String) a[1]) && Tools.isValidMacAddress(mac) && value.indexOf('\0') < 0) {
                keys.add(Map.of("mac", mac, "dimension", (String) a[1], "value", value));
            }
        }

        if (keys.isEmpty()) {
            return Set.of();
        }

        return handle.createQuery("SELECT DISTINCT k.mac FROM jsonb_to_recordset(:keys::jsonb) " +
                        "AS k(mac text, dimension text, value text) " +
                        "WHERE NOT EXISTS (SELECT 1 FROM assets_attributes AS at " +
                        "WHERE at.organization_id = :organization_id AND at.tenant_id = :tenant_id " +
                        "AND at.mac = k.mac AND at.dimension = k.dimension AND at.value = k.value)")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("keys", OM.writeValueAsString(keys))
                .mapTo(String.class)
                .set();
    }

    /*
     * Appended and not written to the state of the asset: a report marks assets in the middle of its transaction,
     * and two reports that locked the same state rows in a different order stopped each other. The evaluation
     * takes the marks over.
     */
    public static void markDirty(Handle handle, UUID organizationId, UUID tenantId, Collection<String> macs) {
        if (!marking || macs.isEmpty()) {
            return;
        }

        handle.createUpdate("INSERT INTO assets_recognition_marks(organization_id, tenant_id, mac, created_at) " +
                        "SELECT :organization_id, :tenant_id, m.mac, NOW() " +
                        "FROM unnest(string_to_array(:macs, ',')) AS m(mac)")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("macs", String.join(",", new TreeSet<>(macs)))
                .execute();
    }

    public void markDirty(UUID organizationId, UUID tenantId, String mac) {
        if (!Tools.isValidMacAddress(mac)) {
            return;
        }

        nzyme.getDatabase().useHandle(handle -> markDirty(handle, organizationId, tenantId, List.of(mac)));
    }

    /*
     * A time and not a change of every state row: an asset is due when it was last evaluated by a run that
     * started before it. This also covers a run that is under way with what was valid before.
     */
    public void markAllDue(UUID organizationId, UUID tenantId) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("INSERT INTO assets_recognition_tenants(organization_id, tenant_id, all_due_since) " +
                                "VALUES(:organization_id, :tenant_id, clock_timestamp()) " +
                                "ON CONFLICT (organization_id, tenant_id) DO UPDATE SET all_due_since = clock_timestamp()")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .execute()
        );
    }

    public void markAllDueEverywhere() {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("INSERT INTO assets_recognition_tenants(organization_id, tenant_id, all_due_since) " +
                                "SELECT t.organization_id, t.uuid, clock_timestamp() FROM auth_tenants AS t " +
                                "ORDER BY t.organization_id, t.uuid " +
                                "ON CONFLICT (organization_id, tenant_id) DO UPDATE SET all_due_since = clock_timestamp()")
                        .execute()
        );
    }

    public record AssetNetwork(List<InetAddress> addresses, Set<UUID> segments) {
        public static final AssetNetwork NONE = new AssetNetwork(List.of(), Set.of());
    }

    public Map<String, AssetNetwork> networksOf(Handle handle, UUID organizationId, UUID tenantId,
                                                Collection<String> macs) {
        if (macs.isEmpty()) {
            return Map.of();
        }

        Map<String, List<InetAddress>> addresses = new HashMap<>();
        handle.createQuery("SELECT a.mac, host(i.address) AS address FROM assets AS a " +
                        "JOIN assets_ip_addresses AS i ON i.asset_id = a.id " +
                        "WHERE a.organization_id = :organization_id AND a.tenant_id = :tenant_id " +
                        "AND a.mac IN (<macs>) AND i.last_seen >= a.last_seen - interval '" + ADDRESS_MAX_AGE_DAYS +
                        " days' GROUP BY a.mac, i.address ORDER BY a.mac, MAX(i.last_seen) DESC")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bindList("macs", new ArrayList<>(macs))
                .map((rs, ctx) -> Map.entry(rs.getString("mac"), rs.getString("address")))
                .forEach(row -> {
                    List<InetAddress> of = addresses.computeIfAbsent(row.getKey(), k -> new ArrayList<>());
                    if (of.size() < MAX_ADDRESSES_PER_ASSET) {
                        try {
                            of.add(InetAddresses.forString(row.getValue()));
                        } catch (IllegalArgumentException ignored) {
                        }
                    }
                });

        MembershipResolver resolver = nzyme.getEthernet().segmentation().resolver(organizationId, tenantId);
        List<UUID> taps = Tools.getTapUuids(nzyme, organizationId, tenantId);

        Map<String, AssetNetwork> result = new HashMap<>();
        for (Map.Entry<String, List<InetAddress>> asset : addresses.entrySet()) {
            Set<UUID> segments = new HashSet<>();
            for (InetAddress address : asset.getValue()) {
                MembershipResolver.AnyTap found = resolver.resolveForAnyTap(taps, address, null);
                if (found.segment() != null) {
                    segments.add(found.segment().uuid());
                }
                for (Segment candidate : found.candidates()) {
                    segments.add(candidate.uuid());
                }
            }

            result.put(asset.getKey(), new AssetNetwork(asset.getValue(), segments));
        }

        return result;
    }

    public List<RecognitionEntry> findActiveOfAsset(UUID organizationId, UUID tenantId, String mac) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM assets_recognitions WHERE organization_id = :organization_id " +
                                "AND tenant_id = :tenant_id AND mac = :mac AND ended_at IS NULL " +
                                "ORDER BY category_name ASC, definition_name ASC LIMIT :limit")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("mac", mac)
                        .bind("limit", MAX_LISTED_RECOGNITIONS)
                        .map(DeviceRecognition::entry)
                        .list()
        );
    }

    public List<RecognitionEntry> findEndedOfAsset(UUID organizationId, UUID tenantId, String mac, int limit) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM assets_recognitions WHERE organization_id = :organization_id " +
                                "AND tenant_id = :tenant_id AND mac = :mac AND ended_at IS NOT NULL " +
                                "ORDER BY ended_at DESC LIMIT :limit")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("mac", mac)
                        .bind("limit", limit)
                        .map(DeviceRecognition::entry)
                        .list()
        );
    }

    public record ListedRecognition(String definitionId, String definitionName, String categoryId, String categoryName,
                                    boolean vampire, boolean conflicting) { }

    public Map<String, List<ListedRecognition>> findActiveOfMacs(UUID organizationId, UUID tenantId,
                                                                 Collection<String> macs) {
        if (macs.isEmpty()) {
            return Map.of();
        }

        Map<String, List<ListedRecognition>> result = new HashMap<>();
        nzyme.getDatabase().useHandle(handle ->
                handle.createQuery("SELECT mac, definition_id, definition_name, category_id, category_name, vampire, " +
                                "conflicting FROM assets_recognitions WHERE organization_id = :organization_id " +
                                "AND tenant_id = :tenant_id AND mac IN (<macs>) AND ended_at IS NULL " +
                                "ORDER BY mac, " + LISTED_ORDER)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bindList("macs", new ArrayList<>(macs))
                        .map((rs, ctx) -> Map.entry(rs.getString("mac"), new ListedRecognition(
                                rs.getString("definition_id"), rs.getString("definition_name"),
                                rs.getString("category_id"), rs.getString("category_name"),
                                rs.getBoolean("vampire"), rs.getBoolean("conflicting"))))
                        .forEach(row -> {
                            List<ListedRecognition> of = result.computeIfAbsent(row.getKey(), k -> new ArrayList<>());
                            if (of.size() < MAX_LISTED_RECOGNITIONS) {
                                of.add(row.getValue());
                            }
                        })
        );

        return result;
    }

    public record Vampire(String mac, UUID assetUuid, @Nullable String hostname, String definitionId,
                          String definitionName, String categoryName) { }

    public record Vampires(List<Vampire> open, long excluded, boolean limited) {

        public long openAssets() {
            return open.stream().map(Vampire::mac).distinct().count();
        }

    }

    public Vampires findVampires(UUID organizationId, UUID tenantId, @Nullable List<UUID> taps,
                                 @Nullable DateTime activeSince) {
        if (taps != null && taps.isEmpty()) {
            return new Vampires(List.of(), 0, false);
        }

        record Row(Vampire vampire, String categoryId, List<String> ancestorIds) { }

        String recorded = taps == null ? "" : "AND EXISTS (SELECT 1 FROM assets_activity AS act " +
                "WHERE act.organization_id = r.organization_id AND act.tenant_id = r.tenant_id AND act.mac = r.mac " +
                "AND act.tap_uuid IN (<taps>) AND act.bucket >= :active_since) ";

        return nzyme.getDatabase().withHandle(handle -> {
            Query query = handle.createQuery("SELECT r.mac, a.uuid AS asset_uuid, r.definition_id, " +
                            "r.definition_name, r.category_id, r.category_name, r.ancestor_ids, " +
                            "(SELECT h.hostname FROM assets_hostnames AS h WHERE h.asset_id = a.id " +
                            "ORDER BY h.last_seen DESC, h.hostname ASC LIMIT 1) AS hostname " +
                            "FROM assets_recognitions AS r JOIN assets AS a ON a.organization_id = r.organization_id " +
                            "AND a.tenant_id = r.tenant_id AND a.mac = r.mac " +
                            "WHERE r.organization_id = :organization_id AND r.tenant_id = :tenant_id " +
                            "AND r.ended_at IS NULL AND r.vampire " + recorded +
                            "ORDER BY r.first_recognized_at DESC, r.id DESC LIMIT :limit")
                    .bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .bind("limit", MAX_LISTED_VAMPIRES + 1);
            if (taps != null) {
                query.bindList("taps", taps).bind("active_since", activeSince);
            }

            List<Row> rows = query.map((rs, ctx) -> new Row(
                    new Vampire(rs.getString("mac"), UUID.fromString(rs.getString("asset_uuid")),
                            rs.getString("hostname"), rs.getString("definition_id"), rs.getString("definition_name"),
                            rs.getString("category_name")),
                    rs.getString("category_id"), RecognitionExclusions.strings(rs.getString("ancestor_ids")))).list();

            boolean limited = rows.size() > MAX_LISTED_VAMPIRES;
            if (limited) {
                rows = rows.subList(0, MAX_LISTED_VAMPIRES);
            }

            Map<RecognitionExclusionEntry, RecognitionExclusionMatcher> exclusions = rows.isEmpty() ? Map.of()
                    : this.exclusions.compileAlertExclusions(handle, organizationId, tenantId);

            Map<String, AssetNetwork> networks = Map.of();
            if (exclusions.values().stream().anyMatch(RecognitionExclusionMatcher::needsAddresses)) {
                Set<String> macs = new TreeSet<>();
                rows.forEach(row -> macs.add(row.vampire().mac()));
                networks = networksOf(handle, organizationId, tenantId, macs);
            }

            List<Vampire> open = new ArrayList<>();
            for (Row row : rows) {
                Vampire vampire = row.vampire();
                if (RecognitionExclusions.covering(exclusions, vampire.definitionId(), row.categoryId(),
                        row.ancestorIds(), vampire.mac(), networks.getOrDefault(vampire.mac(), AssetNetwork.NONE)).isEmpty()) {
                    open.add(vampire);
                }
            }

            return new Vampires(open, rows.size() - open.size(), limited);
        });
    }

    public Map<String, Long> countActiveByDefinition(UUID organizationId, UUID tenantId) {
        Map<String, Long> result = new HashMap<>();
        nzyme.getDatabase().useHandle(handle ->
                handle.createQuery("SELECT d.id, COUNT(DISTINCT d.mac) AS assets FROM (" +
                                "SELECT definition_id AS id, mac FROM assets_recognitions " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                "AND ended_at IS NULL UNION ALL " +
                                "SELECT jsonb_array_elements_text(ancestor_ids), mac FROM assets_recognitions " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                "AND ended_at IS NULL) AS d GROUP BY d.id")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .map((rs, ctx) -> Map.entry(rs.getString("id"), rs.getLong("assets")))
                        .forEach(row -> result.put(row.getKey(), row.getValue()))
        );

        return result;
    }

    public Map<String, Long> countActiveByCategory(UUID organizationId, UUID tenantId) {
        Map<String, Long> result = new HashMap<>();
        nzyme.getDatabase().useHandle(handle ->
                handle.createQuery("SELECT category_id, COUNT(DISTINCT mac) AS assets FROM assets_recognitions " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                "AND ended_at IS NULL GROUP BY category_id")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .map((rs, ctx) -> Map.entry(rs.getString("category_id"), rs.getLong("assets")))
                        .forEach(row -> result.put(row.getKey(), row.getValue()))
        );

        return result;
    }

    public record EvaluationState(@Nullable DateTime evaluatedAt, boolean due, boolean forwards) { }

    public Optional<EvaluationState> evaluationStateOf(UUID organizationId, UUID tenantId, String mac) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT s.evaluated_at, s.forwards, (s.due_at <= NOW() " +
                                "OR s.evaluated_at < m.all_due_since) IS TRUE AS due " +
                                "FROM assets_recognition_state AS s LEFT JOIN assets_recognition_tenants AS m " +
                                "ON m.organization_id = s.organization_id AND m.tenant_id = s.tenant_id " +
                                "WHERE s.organization_id = :organization_id AND s.tenant_id = :tenant_id " +
                                "AND s.mac = :mac")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("mac", mac)
                        .map((rs, ctx) -> new EvaluationState(
                                rs.getTimestamp("evaluated_at") == null ? null : new DateTime(rs.getTimestamp("evaluated_at")),
                                rs.getBoolean("due"), rs.getBoolean("forwards")))
                        .findOne()
        );
    }

    public record Backlog(long dueAssets, @Nullable DateTime oldestDueSince) { }

    public void runStarted() {
        lastRunAt = DateTime.now();
    }

    public Optional<DateTime> lastRunAt() {
        return Optional.ofNullable(lastRunAt);
    }

    public Optional<DateTime> lastEvaluatedAt(UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT MAX(evaluated_at) AS last FROM assets_recognition_state " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .map((rs, ctx) -> Optional.ofNullable(rs.getTimestamp("last")).map(DateTime::new))
                        .one()
        );
    }

    /*
     * Counted from the later of due time and creation, so that newly listed assets are not overdue at once.
     * Tenants that were deleted leave their assets behind, which nothing evaluates.
     */
    private static final String WAITING =
            "SELECT GREATEST(s.due_at, s.created_at) AS since FROM assets_recognition_state AS s " +
            "JOIN auth_tenants AS t ON t.uuid = s.tenant_id WHERE s.due_at <= NOW() <scope> " +
            "UNION ALL " +
            "SELECT m.all_due_since AS since FROM assets_recognition_tenants AS m " +
            "JOIN assets_recognition_state AS s ON s.organization_id = m.organization_id " +
            "AND s.tenant_id = m.tenant_id AND s.evaluated_at < m.all_due_since AND s.due_at > NOW() " +
            "WHERE TRUE <scope>";

    public Backlog backlog() {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) AS c, MIN(since) AS oldest FROM (" + WAITING + ") AS w")
                        .define("scope", "")
                        .map((rs, ctx) -> new Backlog(rs.getLong("c"),
                                rs.getTimestamp("oldest") == null ? null : new DateTime(rs.getTimestamp("oldest"))))
                        .one()
        );
    }

    public Backlog backlog(UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(*) AS c, MIN(since) AS oldest FROM (" + WAITING + ") AS w")
                        .define("scope", "AND s.organization_id = :organization_id AND s.tenant_id = :tenant_id")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .map((rs, ctx) -> new Backlog(rs.getLong("c"),
                                rs.getTimestamp("oldest") == null ? null : new DateTime(rs.getTimestamp("oldest"))))
                        .one()
        );
    }

    static RecognitionEntry entry(ResultSet rs, StatementContext ctx) throws SQLException {
        List<RecognitionEvidenceEntry> evidence;
        try {
            evidence = OM.readValue(rs.getString("evidence"), new TypeReference<List<RecognitionEvidenceEntry>>() { });
        } catch (Exception e) {
            evidence = List.of();
        }

        return new RecognitionEntry(
                rs.getLong("id"),
                UUID.fromString(rs.getString("uuid")),
                UUID.fromString(rs.getString("organization_id")),
                UUID.fromString(rs.getString("tenant_id")),
                rs.getString("mac"),
                rs.getString("definition_id"),
                rs.getString("definition_name"),
                rs.getString("category_id"),
                rs.getString("category_name"),
                rs.getString("vendor"),
                RecognitionExclusions.strings(rs.getString("ancestor_ids")),
                RecognitionExclusions.strings(rs.getString("ancestor_names")),
                rs.getBoolean("vampire"),
                rs.getBoolean("conflicting"),
                rs.getInt("score"),
                rs.getInt("threshold"),
                evidence,
                rs.getLong("definitions_version"),
                new DateTime(rs.getTimestamp("first_recognized_at")),
                new DateTime(rs.getTimestamp("last_confirmed_at")),
                rs.getTimestamp("ended_at") == null ? null : new DateTime(rs.getTimestamp("ended_at")),
                rs.getString("end_reason")
        );
    }

}
