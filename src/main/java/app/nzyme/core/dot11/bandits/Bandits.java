package app.nzyme.core.dot11.bandits;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.connect.ConnectDataRefresher;
import app.nzyme.core.connect.ConnectDataset;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.util.MetricNames;
import app.nzyme.plugin.RegistryKey;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.joda.time.DateTime;

import java.nio.file.Path;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

public class Bandits {

    private static final Logger LOG = LogManager.getLogger(Bandits.class);

    public static final int MAX_CUSTOM_BANDITS = 500;
    public static final int MAX_DISABLED_BANDITS = 10_000;
    public static final int MAX_NAME_LENGTH = 128;

    public static final int TENANT_STATE_SECONDS = 30;

    private static final int LONG_MATCHING_SHARE_OF_POOL = 4;

    private final NzymeNode nzyme;
    private final ConnectDataset dataset;
    private final ConnectDataRefresher refresher;
    private final BanditDetections detections;
    private final BanditExclusions exclusions;
    private final BanditSenderNames senderNames;
    private final DeviceRecognitions recognitions;
    private final DeviceRecognitionExclusions recognitionExclusions;

    private final Cache<String, TenantState> tenantStates = CacheBuilder.newBuilder()
            .maximumSize(1000)
            .expireAfterWrite(TENANT_STATE_SECONDS, TimeUnit.SECONDS)
            .build();
    private final Cache<String, Boolean> warned = CacheBuilder.newBuilder()
            .expireAfterWrite(10, TimeUnit.MINUTES)
            .maximumSize(10_000)
            .build();

    private final Cache<String, Boolean> alertsRaised = CacheBuilder.newBuilder()
            .expireAfterWrite(1, TimeUnit.MINUTES)
            .maximumSize(500_000)
            .build();

    private final Cache<UUID, String> resumeAfter = CacheBuilder.newBuilder()
            .expireAfterWrite(10, TimeUnit.MINUTES)
            .maximumSize(10_000)
            .build();

    private volatile long matchingBudgetMs = BanditScan.MAX_MATCHING_MS_PER_REPORT;

    private final Semaphore longMatching;

    @Nullable
    private volatile BanditDefinitions catalog = null;
    @Nullable
    private volatile DateTime loadedAt = null;

    public record Configuration(boolean detectionEnabled,
                                boolean connectEnabled,
                                boolean alertOnConnect,
                                boolean alertOnCustom) { }

    public record CustomBandit(long id,
                               UUID uuid,
                               UUID organizationId,
                               UUID tenantId,
                               String name,
                               @Nullable String description,
                               List<BanditRule> rules,
                               int unusableRules,
                               DateTime createdAt,
                               DateTime updatedAt) {

        public BanditDefinition definition() {
            return new BanditDefinition(BanditSource.CUSTOM, uuid.toString(), name, description, null, true, null,
                    rules);
        }

    }

    public record Disabled(BanditSource source, String id, DateTime at, @Nullable String byName) { }

    record TenantState(Configuration configuration,
                       BanditMatcher custom,
                       Set<String> customIds,
                       Set<String> disabled,
                       List<BanditExclusions.Exclusion> exclusions,
                       DeviceRecognitionExclusions.Enabled recognitionExclusions) { }

    public Bandits(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.detections = new BanditDetections(nzyme);
        this.exclusions = new BanditExclusions(nzyme);
        this.senderNames = new BanditSenderNames(nzyme);
        this.recognitions = new DeviceRecognitions(nzyme);
        this.recognitionExclusions = new DeviceRecognitionExclusions(nzyme);
        this.longMatching = new Semaphore(
                Math.max(1, nzyme.getConfiguration().performance().databasePoolSize() / LONG_MATCHING_SHARE_OF_POOL));

        this.dataset = ConnectDataset.create(nzyme, "wifi-device-definitions",
                List.of("data", "wifi-devices", "definitions"), false, new ConnectDataset.Consumer() {
                    @Override
                    public void load(Path file) throws Exception {
                        BanditDefinitions loaded = BanditDefinitions.load(file);
                        if (loaded.skippedDefinitions() > 0 || loaded.skippedRules() > 0) {
                            LOG.warn("<{}> WiFi device definitions and <{}> rules of version [{}] could not be "
                                            + "used by this node.", loaded.skippedDefinitions(),
                                    loaded.skippedRules(), loaded.versionHash());
                        }

                        catalog = loaded;
                        loadedAt = DateTime.now();

                        try {
                            recognitionExclusions.definitionsLoaded(loaded);
                        } catch (Exception e) {
                            LOG.warn("Could not update the device definition names of WiFi device recognition "
                                    + "exclusions.", e);
                        }
                    }

                    @Override
                    public void unload() {
                        catalog = null;
                        loadedAt = null;
                    }
                });

        this.refresher = new ConnectDataRefresher(nzyme, "wifi-device-definitions", 1, TimeUnit.HOURS, this::reload);
    }

    public synchronized void initialize() {
        if (!nzyme.getConnect().isEnabled()) {
            dataset.delete();
            return;
        }

        if (dataset.loadFromDisk()) {
            refresher.refresh();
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
            LOG.error("Could not reload WiFi device definitions.", e);
        }
    }

    public Optional<BanditDefinitions> catalog() {
        return Optional.ofNullable(catalog);
    }

    public Optional<BanditDefinitions> catalog(UUID organizationId, UUID tenantId) {
        return tenantState(organizationId, tenantId).configuration().connectEnabled() ? catalog() : Optional.empty();
    }

    public Optional<DateTime> loadedAt() {
        return Optional.ofNullable(loadedAt);
    }

    public BanditDetections detections() {
        return detections;
    }

    public BanditExclusions exclusions() {
        return exclusions;
    }

    public BanditSenderNames senderNames() {
        return senderNames;
    }

    public DeviceRecognitionExclusions recognitionExclusions() {
        return recognitionExclusions;
    }

    public DeviceRecognitions recognitions() {
        return recognitions;
    }

    public Optional<BanditDefinition> findDefinition(BanditSource source, String id, UUID organizationId, UUID tenantId) {
        if (source == BanditSource.CONNECT) {
            BanditDefinitions c = catalog;
            return c == null ? Optional.empty() : c.bandit(id);
        }

        try {
            return findCustom(UUID.fromString(id), organizationId, tenantId).map(CustomBandit::definition);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public Configuration configuration(UUID organizationId, UUID tenantId) {
        return new Configuration(
                booleanValue(BanditRegistryKeys.DETECTION_ENABLED, organizationId, tenantId),
                booleanValue(BanditRegistryKeys.CONNECT_ENABLED, organizationId, tenantId),
                booleanValue(BanditRegistryKeys.ALERT_ON_CONNECT, organizationId, tenantId),
                booleanValue(BanditRegistryKeys.ALERT_ON_CUSTOM, organizationId, tenantId)
        );
    }

    private boolean booleanValue(RegistryKey key, UUID organizationId, UUID tenantId) {
        return Boolean.parseBoolean(nzyme.getDatabaseCoreRegistry().getValue(key.key(), organizationId, tenantId)
                .orElse(key.defaultValue().orElseThrow()));
    }

    static void lock(Handle handle, String key) {
        handle.createQuery("SELECT pg_advisory_xact_lock(hashtext(:key))::text")
                .bind("key", key)
                .mapTo(String.class)
                .list();
    }

    public void changed(UUID organizationId, UUID tenantId) {
        tenantStates.invalidate(organizationId + "/" + tenantId);
    }

    /*
     * A report is judged by the SSIDs and fingerprints in it, a detection holds the ones it ever had. An exclusion
     * therefore matches a detection only while no tap has seen it since the exclusion applied. The rule is the one
     * of BanditDetections.findCovered, over the same taps.
     */
    public Map<UUID, List<BanditExclusions.Exclusion>> excludedBy(List<BanditDetections.Detection> found,
                                                                  List<UUID> accessibleTaps,
                                                                  UUID organizationId,
                                                                  UUID tenantId) {
        List<BanditExclusions.Exclusion> enabled = tenantState(organizationId, tenantId).exclusions();

        Map<UUID, List<BanditExclusions.Exclusion>> named = new HashMap<>();
        for (BanditDetections.Detection detection : found) {
            List<BanditExclusions.Exclusion> naming = enabled.stream()
                    .filter(e -> e.criteria().names(detection))
                    .toList();

            if (!naming.isEmpty()) {
                named.put(detection.uuid(), naming);
            }
        }

        Map<UUID, List<BanditExclusions.Exclusion>> excluded = new HashMap<>();
        detections.findStored(named.keySet(), accessibleTaps).forEach((uuid, stored) -> {
            List<BanditExclusions.Exclusion> by = named.get(uuid).stream()
                    .filter(e -> !stored.lastSeen().isAfter(e.appliedBy()) && e.criteria().covers(stored))
                    .toList();

            if (!by.isEmpty()) {
                excluded.put(uuid, by);
            }
        });

        return excluded;
    }

    public boolean defined(BanditSource source, String id, UUID organizationId, UUID tenantId) {
        if (source == BanditSource.CONNECT) {
            BanditDefinitions c = catalog;
            return c != null && c.bandit(id).isPresent();
        }

        return tenantState(organizationId, tenantId).customIds().contains(id);
    }

    public boolean enabled(BanditSource source, String id, UUID organizationId, UUID tenantId) {
        return !tenantState(organizationId, tenantId).disabled().contains(disabledKey(source, id));
    }

    public static String disabledKey(BanditSource source, String id) {
        return source.name() + ":" + id;
    }

    public Map<String, Disabled> findDisabled(UUID organizationId, UUID tenantId) {
        Map<String, Disabled> disabled = new HashMap<>();

        nzyme.getDatabase().useHandle(handle ->
                handle.createQuery("SELECT bandit_source, bandit_id, disabled_at, disabled_by_name " +
                                "FROM dot11_bandits_disabled WHERE organization_id = :organization_id " +
                                "AND tenant_id = :tenant_id ORDER BY id ASC LIMIT :limit")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("limit", MAX_DISABLED_BANDITS)
                        .map((rs, ctx) -> {
                            BanditSource source = BanditSource.ofName(rs.getString("bandit_source")).orElse(null);

                            return source == null ? null : new Disabled(source, rs.getString("bandit_id"),
                                    new DateTime(rs.getTimestamp("disabled_at")), rs.getString("disabled_by_name"));
                        })
                        .forEach(d -> {
                            if (d != null) {
                                disabled.put(disabledKey(d.source(), d.id()), d);
                            }
                        })
        );

        return disabled;
    }

    public Optional<Disabled> findDisabled(BanditSource source, String id, UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT disabled_at, disabled_by_name FROM dot11_bandits_disabled " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                "AND bandit_source = :bandit_source AND bandit_id = :bandit_id")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("bandit_source", source.name())
                        .bind("bandit_id", id)
                        .map((rs, ctx) -> new Disabled(source, id, new DateTime(rs.getTimestamp("disabled_at")),
                                rs.getString("disabled_by_name")))
                        .findOne()
        );
    }

    public boolean disable(BanditSource source,
                           String id,
                           UUID organizationId,
                           UUID tenantId,
                           @Nullable UUID byUserId,
                           @Nullable String byName,
                           @Nullable String byEmail) {
        boolean disabled = nzyme.getDatabase().inTransaction(handle -> {
            lock(handle, "dot11_bandits_disabled|" + tenantId);

            boolean exists = handle.createQuery("SELECT COUNT(*) FROM dot11_bandits_disabled " +
                            "WHERE tenant_id = :tenant_id AND bandit_source = :bandit_source " +
                            "AND bandit_id = :bandit_id")
                    .bind("tenant_id", tenantId)
                    .bind("bandit_source", source.name())
                    .bind("bandit_id", id)
                    .mapTo(Long.class)
                    .one() > 0;
            if (exists) {
                return true;
            }

            return handle.createUpdate("INSERT INTO dot11_bandits_disabled(organization_id, tenant_id, " +
                            "bandit_source, bandit_id, disabled_by_user_id, disabled_by_name, " +
                            "disabled_by_email, disabled_at) SELECT :organization_id, :tenant_id, " +
                            ":bandit_source, :bandit_id, :by_user_id, :by_name, :by_email, NOW() " +
                            "WHERE (SELECT COUNT(*) FROM dot11_bandits_disabled WHERE tenant_id = :tenant_id) " +
                            "< :limit")
                    .bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .bind("bandit_source", source.name())
                    .bind("bandit_id", id)
                    .bind("by_user_id", byUserId)
                    .bind("by_name", byName)
                    .bind("by_email", byEmail)
                    .bind("limit", MAX_DISABLED_BANDITS)
                    .execute() > 0;
        });

        changed(organizationId, tenantId);
        return disabled;
    }

    public void enable(BanditSource source, String id, UUID organizationId, UUID tenantId) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("DELETE FROM dot11_bandits_disabled WHERE organization_id = :organization_id " +
                                "AND tenant_id = :tenant_id AND bandit_source = :bandit_source " +
                                "AND bandit_id = :bandit_id")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("bandit_source", source.name())
                        .bind("bandit_id", id)
                        .execute()
        );

        changed(organizationId, tenantId);
    }

    public boolean detects(BanditSource source, UUID organizationId, UUID tenantId) {
        Configuration configuration = tenantState(organizationId, tenantId).configuration();

        return configuration.detectionEnabled()
                && (source != BanditSource.CONNECT || configuration.connectEnabled());
    }

    TenantState tenantState(UUID organizationId, UUID tenantId) {
        try {
            return tenantStates.get(organizationId + "/" + tenantId, () -> {
                Set<String> disabled = findDisabled(organizationId, tenantId).keySet();

                List<BanditDefinition> custom = new ArrayList<>();
                Set<String> customIds = new HashSet<>();
                for (CustomBandit bandit : findAllCustom(organizationId, tenantId, MAX_CUSTOM_BANDITS, 0)) {
                    customIds.add(bandit.definition().id());

                    if (!bandit.rules().isEmpty()
                            && !disabled.contains(disabledKey(BanditSource.CUSTOM, bandit.definition().id()))) {
                        custom.add(bandit.definition());
                    }
                }

                return new TenantState(
                        configuration(organizationId, tenantId),
                        new BanditMatcher(custom),
                        customIds,
                        disabled,
                        exclusions.findEnabled(organizationId, tenantId),
                        recognitionExclusions.findEnabled(organizationId, tenantId)
                );
            });
        } catch (Exception e) {
            throw new RuntimeException("Could not load bandits of tenant [" + tenantId + "].", e);
        }
    }

    // The cached state misses an exclusion that another node wrote.
    TenantState withCurrentRecognitionExclusions(Handle handle, Tap tap, TenantState state) {
        if (state.recognitionExclusions().signature()
                .equals(recognitionExclusions.signature(handle, tap.organizationId(), tap.tenantId()))) {
            return state;
        }

        changed(tap.organizationId(), tap.tenantId());

        return new TenantState(state.configuration(), state.custom(), state.customIds(), state.disabled(),
                state.exclusions(), recognitionExclusions.findEnabled(handle, tap.organizationId(), tap.tenantId()));
    }

    public BanditScan scan(Tap tap) {
        TenantState state = tenantState(tap.organizationId(), tap.tenantId());
        BanditDefinitions c = catalog;

        return new BanditScan(nzyme, this, tap, state, c == null ? null : c.matcher(),
                nzyme.getMetrics().timer(MetricNames.DOT11_BANDIT_MATCHING_TIMER));
    }

    public List<CustomBandit> findAllCustom(UUID organizationId, UUID tenantId, int limit, int offset) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM dot11_bandits " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                "ORDER BY name ASC, id ASC LIMIT :limit OFFSET :offset")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .map((rs, ctx) -> customBandit(rs))
                        .list()
        );
    }

    public Optional<CustomBandit> findCustom(UUID uuid) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM dot11_bandits WHERE uuid = :uuid")
                        .bind("uuid", uuid)
                        .map((rs, ctx) -> customBandit(rs))
                        .findOne()
        );
    }

    public Optional<CustomBandit> findCustom(UUID uuid, UUID organizationId, UUID tenantId) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM dot11_bandits WHERE uuid = :uuid " +
                                "AND organization_id = :organization_id AND tenant_id = :tenant_id")
                        .bind("uuid", uuid)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .map((rs, ctx) -> customBandit(rs))
                        .findOne()
        );
    }

    public Optional<String> customSizeError(UUID organizationId,
                                            UUID tenantId,
                                            @Nullable CustomBandit replaced,
                                            List<BanditRule> rules) {
        BanditRules.Size added = BanditRules.size(rules);
        BanditRules.Size before = replaced == null ? new BanditRules.Size(0, 0) : BanditRules.size(replaced.rules());

        BanditRules.Size total = added;
        for (CustomBandit bandit : findAllCustom(organizationId, tenantId, MAX_CUSTOM_BANDITS, 0)) {
            if (replaced == null || bandit.id() != replaced.id()) {
                total = total.plus(BanditRules.size(bandit.rules()));
            }
        }

        if (total.values() > BanditRules.MAX_CUSTOM_VALUES && added.values() > before.values()) {
            return Optional.of("All custom bandits together cannot have more than "
                    + BanditRules.MAX_CUSTOM_VALUES + " values.");
        }

        if (total.patterns() > BanditRules.MAX_CUSTOM_PATTERNS && added.patterns() > before.patterns()) {
            return Optional.of("All custom bandits together cannot have more than "
                    + BanditRules.MAX_CUSTOM_PATTERNS + " values in conditions with a match type other than \""
                    + BanditMatchType.EQUALS.title() + "\".");
        }

        return Optional.empty();
    }

    long matchingBudgetMs() {
        return matchingBudgetMs;
    }

    @Nullable
    String resumeAfter(Tap tap) {
        return resumeAfter.getIfPresent(tap.uuid());
    }

    void resumeAfter(Tap tap, @Nullable String bssid) {
        if (bssid == null) {
            resumeAfter.invalidate(tap.uuid());
        } else {
            resumeAfter.put(tap.uuid(), bssid);
        }
    }

    Semaphore longMatching() {
        return longMatching;
    }

    void matchingStopped(Tap tap, int notCompared, boolean forOthers) {
        if (forOthers) {
            if (warned.asMap().putIfAbsent("others|" + tap.uuid(), true) == null) {
                LOG.warn("Comparing a report of tap [{}] with the WiFi device definitions was stopped after {} ms, "
                                + "because the node was comparing as many other reports for longer as it does at "
                                + "the same time. {} of its BSSIDs were not compared and come first in its next "
                                + "report. Reported once in ten minutes for a tap.",
                        tap.uuid(), BanditScan.LONG_MATCHING_MS, notCompared);
            }

            return;
        }

        if (warned.asMap().putIfAbsent("time|" + tap.uuid(), true) == null) {
            LOG.warn("Comparing a report of tap [{}] with the WiFi device definitions took longer than {} ms. {} of "
                            + "its BSSIDs were not compared and come first in its next report. Custom bandits "
                            + "with many values or regular expressions cause this. Reported once in ten minutes "
                            + "for a tap.",
                    tap.uuid(), matchingBudgetMs, notCompared);
        }
    }

    void reportLimitReached(Tap tap, int matches, int stored) {
        if (warned.asMap().putIfAbsent("report|" + tap.uuid(), true) == null) {
            LOG.warn("A report of tap [{}] had {} matches with bandits or more, of which {} are recorded. "
                            + "Reported once in ten minutes for a tap.", tap.uuid(), matches, stored);
        }
    }

    void recognitionLimitReached(Tap tap) {
        if (warned.asMap().putIfAbsent("recognitions|" + tap.uuid(), true) == null) {
            LOG.warn("A report of tap [{}] had more than {} recognitions of WiFi devices. The others are recorded "
                            + "with its next reports. Reported once in ten minutes for a tap.",
                    tap.uuid(), DeviceRecognitions.MAX_PER_REPORT);
        }
    }

    boolean alertDue(String key) {
        return alertsRaised.asMap().putIfAbsent(key, true) == null;
    }

    public Optional<UUID> createCustom(UUID organizationId,
                                       UUID tenantId,
                                       String name,
                                       @Nullable String description,
                                       List<BanditRule> rules) {
        UUID uuid = UUID.randomUUID();

        int created = nzyme.getDatabase().inTransaction(handle -> {
            lock(handle, "dot11_bandits|" + tenantId);

            return handle.createUpdate("INSERT INTO dot11_bandits(uuid, organization_id, tenant_id, name, " +
                                "description, rules, created_at, updated_at) SELECT :uuid, :organization_id, " +
                                ":tenant_id, :name, :description, CAST(:rules AS jsonb), NOW(), NOW() " +
                                "WHERE (SELECT COUNT(*) FROM dot11_bandits WHERE organization_id = " +
                                ":organization_id AND tenant_id = :tenant_id) < :limit")
                        .bind("uuid", uuid)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("name", name)
                        .bind("description", description)
                        .bind("rules", BanditRules.serialize(rules))
                        .bind("limit", MAX_CUSTOM_BANDITS)
                        .execute();
        });

        changed(organizationId, tenantId);
        return created == 0 ? Optional.empty() : Optional.of(uuid);
    }

    public void updateCustom(CustomBandit bandit, String name, @Nullable String description, List<BanditRule> rules) {
        nzyme.getDatabase().useHandle(handle ->
                handle.createUpdate("UPDATE dot11_bandits SET name = :name, description = :description, " +
                                "rules = CAST(:rules AS jsonb), updated_at = NOW() WHERE id = :id")
                        .bind("id", bandit.id())
                        .bind("name", name)
                        .bind("description", description)
                        .bind("rules", BanditRules.serialize(rules))
                        .execute()
        );

        changed(bandit.organizationId(), bandit.tenantId());
    }

    public void deleteCustom(CustomBandit bandit) {
        nzyme.getDatabase().useTransaction(handle -> {
            handle.createUpdate("DELETE FROM dot11_bandits WHERE id = :id")
                    .bind("id", bandit.id())
                    .execute();

            handle.createUpdate("DELETE FROM dot11_bandits_disabled WHERE tenant_id = :tenant_id " +
                            "AND bandit_source = :bandit_source AND bandit_id = :bandit_id")
                    .bind("tenant_id", bandit.tenantId())
                    .bind("bandit_source", BanditSource.CUSTOM.name())
                    .bind("bandit_id", bandit.uuid().toString())
                    .execute();
        });

        changed(bandit.organizationId(), bandit.tenantId());
    }

    private static CustomBandit customBandit(ResultSet rs) throws SQLException {
        BanditRules.Read rules = BanditRules.read(rs.getString("rules"));

        return new CustomBandit(
                rs.getLong("id"),
                UUID.fromString(rs.getString("uuid")),
                UUID.fromString(rs.getString("organization_id")),
                UUID.fromString(rs.getString("tenant_id")),
                rs.getString("name"),
                rs.getString("description"),
                rules.rules(),
                rules.skipped(),
                new DateTime(rs.getTimestamp("created_at")),
                new DateTime(rs.getTimestamp("updated_at"))
        );
    }

}
