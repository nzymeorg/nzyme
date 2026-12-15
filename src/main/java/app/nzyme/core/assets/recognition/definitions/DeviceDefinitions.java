package app.nzyme.core.assets.recognition.definitions;

import app.nzyme.core.assets.profile.AssetAttributeDimension;
import com.google.common.hash.Hashing;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;
import org.joda.time.DateTimeZone;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

public class DeviceDefinitions {

    private static final Logger LOG = LogManager.getLogger(DeviceDefinitions.class);

    public static final int FORMAT = 1;

    public static final int MAX_FILE_BYTES = 16 * 1024 * 1024;
    public static final int MAX_DEFINITIONS = 20_000;
    public static final int MAX_CATEGORIES = 500;
    public static final int MAX_INDICATORS = 64;
    public static final int MAX_VALUES = 256;
    public static final int MAX_STRING = 256;
    public static final int MAX_DESCRIPTION = 2000;
    private static final int MAX_PARENT_DEPTH = 16;
    private static final int DEFAULT_THRESHOLD = 100;
    private static final int DEFAULT_EVIDENCE_WINDOW_DAYS = 30;
    private static final int MAX_EVIDENCE_WINDOW_DAYS = 3650;

    private static final Pattern ID = Pattern.compile("^[a-z0-9][a-z0-9._-]{0,63}$");
    private static final Pattern DOMAIN = Pattern.compile("^[a-z0-9_]([a-z0-9_-]*[a-z0-9_])?(\\.[a-z0-9_]([a-z0-9_-]*[a-z0-9_])?)+$");

    private static final Pattern VERSION_HASH = Pattern.compile("^[a-f0-9]{8,64}$");

    private static final ObjectMapper OM = JsonMapper.builder().build();

    private final long version;
    private final String versionHash;
    @Nullable
    private final String level;
    private final Map<String, DeviceCategory> categories;
    private final Map<String, DeviceDefinition> definitions;
    private final Map<String, List<DeviceDefinition>> ancestors;
    private final Set<String> watchedDomains;
    private final Set<Observable> observables;
    private final Set<String> dimensions;
    private final int skipped;

    private DeviceDefinitions(long version,
                              String versionHash,
                              @Nullable String level,
                              Map<String, DeviceCategory> categories,
                              Map<String, DeviceDefinition> definitions,
                              int skipped) {
        this.version = version;
        this.versionHash = versionHash;
        this.level = level;
        this.categories = Collections.unmodifiableMap(categories);
        this.definitions = Collections.unmodifiableMap(definitions);
        this.skipped = skipped;

        Map<String, List<DeviceDefinition>> ancestors = new HashMap<>();
        Set<String> watchedDomains = new HashSet<>();
        Set<Observable> observables = EnumSet.noneOf(Observable.class);
        Set<String> dimensions = new TreeSet<>();
        for (DeviceDefinition definition : definitions.values()) {
            List<DeviceDefinition> chain = new ArrayList<>();
            DeviceDefinition parent = definition.parentId() == null ? null : definitions.get(definition.parentId());
            while (parent != null) {
                chain.add(parent);
                parent = parent.parentId() == null ? null : definitions.get(parent.parentId());
            }
            ancestors.put(definition.id(), List.copyOf(chain));

            for (Indicator indicator : definition.indicators()) {
                if (indicator.observable() == Observable.DOMAIN) {
                    watchedDomains.addAll(indicator.values());
                }
                observables.add(indicator.observable());

                AssetAttributeDimension dimension = indicator.observable().dimension();
                if (dimension != null) {
                    dimensions.add(dimension.name());
                }
            }
        }

        this.ancestors = Collections.unmodifiableMap(ancestors);
        this.watchedDomains = Collections.unmodifiableSet(watchedDomains);
        this.observables = Collections.unmodifiableSet(observables);
        this.dimensions = Collections.unmodifiableSet(dimensions);
    }

    public long version() {
        return version;
    }

    public String versionHash() {
        return versionHash;
    }

    @Nullable
    public String level() {
        return level;
    }

    public Collection<DeviceCategory> categories() {
        return categories.values();
    }

    public Optional<DeviceCategory> category(@Nullable String id) {
        return Optional.ofNullable(id == null ? null : categories.get(id));
    }

    public Collection<DeviceDefinition> definitions() {
        return definitions.values();
    }

    public Optional<DeviceDefinition> definition(@Nullable String id) {
        return Optional.ofNullable(id == null ? null : definitions.get(id));
    }

    public List<DeviceDefinition> ancestors(String definitionId) {
        return ancestors.getOrDefault(definitionId, List.of());
    }

    public Set<String> dimensions() {
        return dimensions;
    }

    public int skippedDefinitions() {
        return skipped;
    }

    public int watchedDomainCount() {
        return watchedDomains.size();
    }

    public List<String> watchedDomainsOf(@Nullable String name) {
        if (name == null || name.isEmpty() || name.length() > 253 || watchedDomains.isEmpty()) {
            return List.of();
        }

        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".")) {
            n = n.substring(0, n.length() - 1);
        }

        List<String> result = null;
        int from = 0;
        while (from >= 0 && from < n.length()) {
            String suffix = from == 0 ? n : n.substring(from);
            if (watchedDomains.contains(suffix)) {
                if (result == null) {
                    result = new ArrayList<>(2);
                }
                result.add(suffix);
            }

            int dot = n.indexOf('.', from);
            from = dot < 0 ? -1 : dot + 1;
        }

        return result == null ? List.of() : result;
    }

    public boolean uses(Observable observable) {
        return observables.contains(observable);
    }

    public static DeviceDefinitions load(Path file) throws IOException {
        if (Files.size(file) > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("Device definitions are larger than " + MAX_FILE_BYTES + " bytes.");
        }

        try (InputStream in = Files.newInputStream(file)) {
            return parse(OM.readTree(in));
        }
    }

    public static DeviceDefinitions parse(String json) {
        return parse(OM.readTree(json));
    }

    static DeviceDefinitions parse(@Nullable JsonNode root) {
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("Device definitions are not a JSON object.");
        }

        if (root.path("format").asInt(0) != FORMAT) {
            throw new IllegalArgumentException("Device definitions have format [" + root.path("format").asString("")
                    + "], this node reads format " + FORMAT + ".");
        }

        JsonNode versionNode = root.path("version");
        // Connect answers with version 0 and no definitions while it has none.
        if (!versionNode.isIntegralNumber() || versionNode.asLong() < 0
                || (versionNode.asLong() == 0 && !root.path("definitions").isEmpty())) {
            throw new IllegalArgumentException("Device definitions have no version.");
        }

        // Nodes never go back to an older version, so one from the future would be the last one they take.
        if (versionNode.asLong() > latestPossibleVersion()) {
            throw new IllegalArgumentException("Device definitions have a version that lies in the future.");
        }

        JsonNode categoriesNode = root.path("categories");
        JsonNode definitionsNode = root.path("definitions");
        if (!categoriesNode.isArray() || !definitionsNode.isArray()) {
            throw new IllegalArgumentException("Device definitions have no categories or no definitions.");
        }

        if (categoriesNode.size() > MAX_CATEGORIES || definitionsNode.size() > MAX_DEFINITIONS) {
            throw new IllegalArgumentException("Device definitions have more than " + MAX_CATEGORIES
                    + " categories or " + MAX_DEFINITIONS + " definitions.");
        }

        int skipped = 0;

        Map<String, DeviceCategory> categories = new LinkedHashMap<>();
        for (JsonNode node : categoriesNode) {
            String id = text(node, "id", MAX_STRING);
            String name = text(node, "name", MAX_STRING);
            if (id == null || name == null || !ID.matcher(id).matches() || categories.containsKey(id)) {
                LOG.warn("Skipping device category [{}]: no valid, unique ID or no name.", id);
                continue;
            }

            categories.put(id, new DeviceCategory(id, name, text(node, "description", MAX_DESCRIPTION),
                    node.path("exclusive").asBoolean(false)));
        }

        Map<String, DeviceDefinition> definitions = new LinkedHashMap<>();
        for (JsonNode node : definitionsNode) {
            String id = text(node, "id", MAX_STRING);
            try {
                DeviceDefinition definition = definition(node, categories);
                if (definitions.containsKey(definition.id())) {
                    throw new IllegalArgumentException("ID is used twice");
                }
                definitions.put(definition.id(), definition);
            } catch (IllegalArgumentException e) {
                skipped++;
                LOG.warn("Skipping device definition [{}]: {}.", id, e.getMessage());
            }
        }

        boolean removed = true;
        while (removed) {
            removed = false;
            Iterator<DeviceDefinition> it = definitions.values().iterator();
            while (it.hasNext()) {
                DeviceDefinition definition = it.next();
                if (!validLineage(definition, definitions)) {
                    LOG.warn("Skipping device definition [{}]: its parent is missing, too deep or part of a loop.",
                            definition.id());
                    it.remove();
                    skipped++;
                    removed = true;
                }
            }
        }

        String versionHash = text(root, "version_hash", 64);
        if (versionHash == null || !VERSION_HASH.matcher(versionHash).matches()) {
            versionHash = Hashing.sha256().hashString(Long.toString(versionNode.asLong()), StandardCharsets.UTF_8)
                    .toString().substring(0, 12);
        }

        String level = text(root, "level", 64);

        return new DeviceDefinitions(versionNode.asLong(), versionHash,
                level == null ? null : level.toLowerCase(Locale.ROOT), categories, definitions, skipped);
    }

    private static boolean validLineage(DeviceDefinition definition, Map<String, DeviceDefinition> definitions) {
        String parent = definition.parentId();
        int depth = 0;
        while (parent != null) {
            DeviceDefinition p = definitions.get(parent);
            if (p == null || parent.equals(definition.id()) || ++depth > MAX_PARENT_DEPTH) {
                return false;
            }
            parent = p.parentId();
        }

        return true;
    }

    private static DeviceDefinition definition(JsonNode node, Map<String, DeviceCategory> categories) {
        String id = text(node, "id", MAX_STRING);
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("no valid ID");
        }

        String name = text(node, "name", MAX_STRING);
        if (name == null) {
            throw new IllegalArgumentException("no name");
        }

        String category = text(node, "category", MAX_STRING);
        if (category == null || !categories.containsKey(category)) {
            throw new IllegalArgumentException("unknown category [" + category + "]");
        }

        JsonNode indicatorsNode = node.path("indicators");
        if (!indicatorsNode.isArray() || indicatorsNode.size() > MAX_INDICATORS) {
            throw new IllegalArgumentException("no indicators or more than " + MAX_INDICATORS);
        }

        List<Indicator> indicators = new ArrayList<>();
        Set<String> indicatorIds = new HashSet<>();
        int position = 0;
        for (JsonNode indicatorNode : indicatorsNode) {
            position++;
            Indicator indicator = indicator(indicatorNode, position);
            if (indicator == null) {
                // An indicator this node cannot read may be a required one.
                if (indicatorNode.path("required").asBoolean(false)) {
                    throw new IllegalArgumentException("required indicator " + position + " cannot be read");
                }
                continue;
            }

            if (!indicatorIds.add(indicator.id())) {
                throw new IllegalArgumentException("indicator ID [" + indicator.id() + "] is used twice");
            }
            indicators.add(indicator);
        }

        int threshold = node.path("threshold").asInt(DEFAULT_THRESHOLD);
        int reachable = 0;
        for (Indicator indicator : indicators) {
            reachable += Math.max(0, indicator.weight());
        }
        if (threshold <= 0 || reachable < threshold) {
            throw new IllegalArgumentException("its indicators cannot reach the threshold of " + threshold);
        }

        int window = node.path("evidence_window_days").asInt(DEFAULT_EVIDENCE_WINDOW_DAYS);
        if (window < 1 || window > MAX_EVIDENCE_WINDOW_DAYS) {
            throw new IllegalArgumentException("evidence window of " + window + " days");
        }

        String parent = text(node, "parent", MAX_STRING);

        return new DeviceDefinition(id, name, category, text(node, "vendor", MAX_STRING), parent,
                text(node, "description", MAX_DESCRIPTION), node.path("vampire").asBoolean(false),
                text(node, "vampire_reason", MAX_DESCRIPTION), threshold, window, List.copyOf(indicators));
    }

    @Nullable
    private static Indicator indicator(JsonNode node, int position) {
        Optional<Observable> observable = Observable.ofKey(text(node, "observable", MAX_STRING));
        Optional<MatchType> match = MatchType.ofKey(text(node, "match", MAX_STRING));
        JsonNode valuesNode = node.path("values");
        JsonNode weightNode = node.path("weight");
        if (observable.isEmpty() || match.isEmpty() || !valuesNode.isArray() || valuesNode.isEmpty()
                || valuesNode.size() > MAX_VALUES || !weightNode.isIntegralNumber()
                || Math.abs(weightNode.asLong()) > 100_000) {
            return null;
        }

        List<String> values = new ArrayList<>();
        for (JsonNode valueNode : valuesNode) {
            String value = valueNode.isString() ? clean(valueNode.asString()) : null;
            if (value == null || value.isEmpty() || value.length() > MAX_STRING) {
                return null;
            }

            value = value.toLowerCase(Locale.ROOT);
            if (observable.get() == Observable.DOMAIN) {
                if (value.startsWith("*.")) {
                    value = value.substring(2);
                }
                if (!DOMAIN.matcher(value).matches()) {
                    return null;
                }
            }
            values.add(value);
        }

        String id = text(node, "id", MAX_STRING);

        return new Indicator(id == null ? "indicator-" + position : id, observable.get(),
                observable.get() == Observable.DOMAIN ? MatchType.EQUALS : match.get(), List.copyOf(values),
                weightNode.asInt(), node.path("required").asBoolean(false), text(node, "description", MAX_DESCRIPTION));
    }

    @Nullable
    private static String text(JsonNode node, String field, int maxLength) {
        JsonNode value = node.path(field);
        if (!value.isString()) {
            return null;
        }

        String s = clean(value.asString());
        if (s.isEmpty()) {
            return null;
        }

        return s.length() > maxLength ? s.substring(0, maxLength) : s;
    }

    // PostgreSQL takes no NUL character.
    private static String clean(String text) {
        StringBuilder cleaned = new StringBuilder(text.length());
        text.codePoints()
                .filter(c -> !Character.isISOControl(c) && Character.getType(c) != Character.FORMAT
                        && c != 0x2028 && c != 0x2029)
                .forEach(cleaned::appendCodePoint);

        return cleaned.toString().trim();
    }

    // The version is the time of the release, written as a number like 20261214164041.
    public static long latestPossibleVersion() {
        return Long.parseLong(DateTime.now(DateTimeZone.UTC).plusDays(1).toString("yyyyMMddHHmmss"));
    }

}
