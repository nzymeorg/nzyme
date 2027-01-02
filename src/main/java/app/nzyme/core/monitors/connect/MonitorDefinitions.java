package app.nzyme.core.monitors.connect;

import app.nzyme.core.assets.recognition.definitions.DeviceDefinitions;
import app.nzyme.core.monitors.MonitorEvaluation;
import app.nzyme.core.monitors.MonitorType;
import app.nzyme.core.util.NameInput;
import app.nzyme.core.util.filters.FilterParser;
import app.nzyme.core.util.filters.FilterScope;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.FilterValueCheck;
import app.nzyme.core.util.filters.Filters;
import com.google.common.hash.Hashing;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.ConnectionException;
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
import java.sql.SQLException;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public class MonitorDefinitions {

    private static final Logger LOG = LogManager.getLogger(MonitorDefinitions.class);

    public static final int FORMAT = 1;

    public static final int MAX_FILE_BYTES = 16 * 1024 * 1024;
    public static final int MAX_DEFINITIONS = 5000;
    public static final int MAX_CATEGORIES = 500;

    public static final int MAX_NAME_LENGTH = 255;
    public static final int MAX_TEXT_LENGTH = 2000;
    public static final int MAX_FILTERS_LENGTH = 100_000;
    public static final int MAX_MINUTES = 10080;

    private static final Pattern ID = Pattern.compile("^[a-z0-9][a-z0-9._-]{0,63}$");
    private static final Pattern VERSION_HASH = Pattern.compile("^[a-f0-9]{8,64}$");
    private static final Pattern LEVEL = Pattern.compile("^[a-z]{1,32}$");
    private static final List<String> LEVELS = List.of("free", "defend", "mission");

    private static final ObjectMapper OM = JsonMapper.builder().build();

    private final long version;
    private final String versionHash;
    @Nullable
    private final String level;
    private final Map<String, MonitorDefinition> definitions;
    private final int categoryCount;
    private final int skippedDefinitions;
    private final Map<String, UnsupportedMonitorDefinition> unsupported;

    private MonitorDefinitions(long version,
                               String versionHash,
                               @Nullable String level,
                               Map<String, MonitorDefinition> definitions,
                               int categoryCount,
                               int skippedDefinitions,
                               Map<String, UnsupportedMonitorDefinition> unsupported) {
        this.version = version;
        this.versionHash = versionHash;
        this.level = level;
        this.definitions = Collections.unmodifiableMap(definitions);
        this.categoryCount = categoryCount;
        this.skippedDefinitions = skippedDefinitions;
        this.unsupported = Collections.unmodifiableMap(unsupported);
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

    public Collection<MonitorDefinition> definitions() {
        return definitions.values();
    }

    public Optional<MonitorDefinition> definition(@Nullable String id) {
        return Optional.ofNullable(id == null ? null : definitions.get(id));
    }

    public int categoryCount() {
        return categoryCount;
    }

    public int skippedDefinitions() {
        return skippedDefinitions;
    }

    public int unsupportedDefinitions() {
        return unsupported.size();
    }

    public Collection<UnsupportedMonitorDefinition> unsupported() {
        return unsupported.values();
    }

    public Optional<UnsupportedMonitorDefinition> unsupportedDefinition(@Nullable String id) {
        return Optional.ofNullable(id == null ? null : unsupported.get(id));
    }

    // Throws FilterValueCheck.InvalidValueException for filters with a value that cannot be used.
    public interface ValueCheck {
        void check(Filters filters, FilterSqlFragment sql);
    }

    public static MonitorDefinitions load(Path file, @Nullable ValueCheck valueCheck) throws IOException {
        if (Files.size(file) > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("Monitor definitions are larger than " + MAX_FILE_BYTES + " bytes.");
        }

        try (InputStream in = Files.newInputStream(file)) {
            return parse(OM.readTree(in), valueCheck);
        }
    }

    public static MonitorDefinitions parse(String json) {
        return parse(json, null);
    }

    public static MonitorDefinitions parse(String json, @Nullable ValueCheck valueCheck) {
        return parse(OM.readTree(json), valueCheck);
    }

    static MonitorDefinitions parse(@Nullable JsonNode root, @Nullable ValueCheck valueCheck) {
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("Monitor definitions are not a JSON object.");
        }

        JsonNode format = root.path("format");
        if (!format.isIntegralNumber() || format.asLong() != FORMAT) {
            throw new IllegalArgumentException("Monitor definitions are of a format this node does not know.");
        }

        JsonNode versionNode = root.path("version");
        if (!versionNode.isIntegralNumber() || versionNode.asLong() < 0) {
            throw new IllegalArgumentException("Monitor definitions have no valid version.");
        }

        // Monitors never go back to an older version, so one from the future would be the last one they take.
        if (versionNode.asLong() > DeviceDefinitions.latestPossibleVersion()) {
            throw new IllegalArgumentException("Monitor definitions have a version that lies in the future.");
        }

        String documentLevel = level(root);

        JsonNode entries = root.path("definitions");
        if (!entries.isArray()) {
            throw new IllegalArgumentException("Monitor definitions have no list of definitions.");
        }

        Map<String, String> categories = new HashMap<>();
        for (JsonNode category : root.path("categories")) {
            String id = text(category, "id", 64);
            String name = text(category, "name", MAX_NAME_LENGTH);
            if (categories.size() < MAX_CATEGORIES && id != null && name != null) {
                categories.putIfAbsent(id, name);
            }
        }

        Map<String, MonitorDefinition> definitions = new LinkedHashMap<>();
        Set<String> usedCategories = new HashSet<>();
        Map<String, UnsupportedMonitorDefinition> unsupported = new LinkedHashMap<>();
        int skipped = 0;

        for (JsonNode entry : entries) {
            String id = text(entry, "id", 64);
            String name = text(entry, "name", MAX_NAME_LENGTH);
            Integer triggerCondition = number(entry, "trigger_condition", 0, Integer.MAX_VALUE);
            Integer interval = number(entry, "interval", 1, MAX_MINUTES);
            Integer lookback = number(entry, "lookback", 1, MAX_MINUTES);
            String typeName = text(entry, "type", 64);
            JsonNode filtersNode = entry.path("filters");
            JsonNode alertingNode = entry.path("alerting_enabled");
            boolean alertingReadable = alertingNode.isMissingNode() || alertingNode.isNull()
                    || alertingNode.isBoolean();

            if (definitions.size() + unsupported.size() >= MAX_DEFINITIONS || id == null
                    || !ID.matcher(id).matches() || name == null || definitions.containsKey(id)
                    || unsupported.containsKey(id) || triggerCondition == null || interval == null
                    || lookback == null || typeName == null || !filtersNode.isObject() || !alertingReadable) {
                skipped++;
                continue;
            }

            String level = level(entry);
            String category = categories.get(text(entry, "category", 64));
            boolean alertingEnabled = !alertingNode.isBoolean() || alertingNode.booleanValue();

            MonitorType type;
            String filters;
            try {
                type = MonitorType.valueOf(typeName);
                filters = filters(filtersNode, type, valueCheck);
            } catch (FilterValueCheck.TimedOutException e) {
                throw databaseUnavailable(e);
            } catch (FilterValueCheck.InvalidValueException e) {
                skipped++;
                continue;
            } catch (IllegalArgumentException e) {
                if (aboveLevel(level, documentLevel)) {
                    skipped++;
                    continue;
                }

                if (category != null) {
                    usedCategories.add(category);
                }

                unsupported.put(id, new UnsupportedMonitorDefinition(
                        id,
                        name,
                        text(entry, "description", MAX_TEXT_LENGTH, true),
                        category,
                        level,
                        typeName,
                        triggerCondition,
                        interval,
                        lookback,
                        alertingEnabled,
                        time(entry, "added_at")
                ));
                continue;
            } catch (RuntimeException e) {
                // A skipped definition stays skipped until the next release, while a failed load is tried again.
                if (isDatabaseUnavailable(e)) {
                    throw databaseUnavailable(e);
                }

                LOG.warn("Could not check the filters of monitor definition [{}]. Skipping it.", id, e);
                skipped++;
                continue;
            }

            if (filters == null || aboveLevel(level, documentLevel)) {
                skipped++;
                continue;
            }

            if (category != null) {
                usedCategories.add(category);
            }

            definitions.put(id, new MonitorDefinition(
                    id,
                    name,
                    text(entry, "description", MAX_TEXT_LENGTH, true),
                    text(entry, "guidance", MAX_TEXT_LENGTH, true),
                    category,
                    level,
                    type,
                    filters,
                    triggerCondition,
                    interval,
                    lookback,
                    alertingEnabled,
                    time(entry, "added_at")
            ));
        }

        String versionHash = text(root, "version_hash", 64);
        if (versionHash == null || !VERSION_HASH.matcher(versionHash).matches()) {
            versionHash = Hashing.sha256().hashString(Long.toString(versionNode.asLong()), StandardCharsets.UTF_8)
                    .toString().substring(0, 12);
        }

        return new MonitorDefinitions(
                versionNode.asLong(),
                versionHash,
                documentLevel,
                definitions,
                usedCategories.size(),
                skipped,
                unsupported
        );
    }

    /*
     * Returned in the form monitors store, so that a monitor and its definition can be compared. Null for filters
     * that select everything or are nested too deep to take exclusions. Throws for filters that this node cannot
     * turn into a query.
     */
    @Nullable
    private static String filters(JsonNode node, MonitorType type, @Nullable ValueCheck valueCheck) {
        String json = OM.writeValueAsString(node);
        if (json.length() > MAX_FILTERS_LENGTH) {
            return null;
        }

        Filters parsed = FilterParser.parseFiltersQueryParameter(json, FilterScope.none());
        if (parsed.root().items().isEmpty() || FilterParser.sizeOf(parsed.root()).depth() >= FilterParser.MAX_DEPTH) {
            return null;
        }

        FilterSqlFragment sql = FilterSql.generate(parsed, MonitorEvaluation.filterProvider(type));
        if (valueCheck != null) {
            valueCheck.check(parsed, sql);
        }

        // Read again as a monitor reads it: the shape from before groups existed can hold a field without conditions.
        String stored = FilterParser.serialize(parsed);
        try {
            FilterParser.parseFiltersQueryParameter(stored, FilterScope.none());
        } catch (IllegalArgumentException e) {
            return null;
        }

        return stored;
    }

    @Nullable
    private static Integer number(JsonNode node, String field, int minimum, int maximum) {
        JsonNode value = node.path(field);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() < minimum
                || value.asInt() > maximum) {
            return null;
        }

        return value.asInt();
    }

    @Nullable
    private static DateTime time(JsonNode node, String field) {
        String value = text(node, field, 64);
        if (value == null) {
            return null;
        }

        try {
            return DateTime.parse(value).withZone(DateTimeZone.UTC);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static IllegalStateException databaseUnavailable(RuntimeException cause) {
        return new IllegalStateException("The database could not check the monitor definitions.", cause);
    }

    // No connection (08), out of resources (53) or shutting down (57).
    private static boolean isDatabaseUnavailable(RuntimeException e) {
        if (e instanceof ConnectionException) {
            return true;
        }

        return e.getCause() instanceof SQLException cause && cause.getSQLState() != null
                && Stream.of("08", "53", "57").anyMatch(cause.getSQLState()::startsWith);
    }

    private static boolean aboveLevel(@Nullable String level, @Nullable String documentLevel) {
        if (level == null || documentLevel == null) {
            return false;
        }

        int rank = LEVELS.indexOf(level);
        int documentRank = LEVELS.indexOf(documentLevel);

        return rank >= 0 && documentRank >= 0 && rank > documentRank;
    }

    @Nullable
    private static String level(JsonNode node) {
        String level = text(node, "level", 32);
        return level != null && LEVEL.matcher(level).matches() ? level : null;
    }

    @Nullable
    private static String text(JsonNode node, String field, int maxLength) {
        return text(node, field, maxLength, false);
    }

    @Nullable
    private static String text(JsonNode node, String field, int maxLength, boolean keepLineBreaks) {
        JsonNode value = node.path(field);
        if (!value.isString()) {
            return null;
        }

        String text = NameInput.withoutControlCharacters(value.asString(), keepLineBreaks).trim();
        return text.isEmpty() || text.length() > maxLength ? null : text;
    }

}
