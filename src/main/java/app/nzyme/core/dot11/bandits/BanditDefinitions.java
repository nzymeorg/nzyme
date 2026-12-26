package app.nzyme.core.dot11.bandits;

import com.google.common.hash.Hashing;
import jakarta.annotation.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

public class BanditDefinitions {

    public static final int FORMAT = 1;

    public static final int MAX_FILE_BYTES = 16 * 1024 * 1024;
    public static final int MAX_DEFINITIONS = 5000;

    private static final Pattern ID = Pattern.compile("^[a-z0-9][a-z0-9._-]{0,63}$");
    private static final Pattern VERSION_HASH = Pattern.compile("^[a-f0-9]{8,64}$");
    private static final Pattern LEVEL = Pattern.compile("^[a-z]{1,32}$");

    private static final ObjectMapper OM = JsonMapper.builder().build();

    private final long version;
    private final String versionHash;
    @Nullable
    private final String level;
    private final Map<String, BanditDefinition> definitions;
    private final int skippedDefinitions;
    private final int skippedRules;
    private final BanditMatcher matcher;

    private BanditDefinitions(long version,
                              String versionHash,
                              @Nullable String level,
                              Map<String, BanditDefinition> definitions,
                              int skippedDefinitions,
                              int skippedRules) {
        this.version = version;
        this.versionHash = versionHash;
        this.level = level;
        this.definitions = Collections.unmodifiableMap(definitions);
        this.skippedDefinitions = skippedDefinitions;
        this.skippedRules = skippedRules;
        this.matcher = new BanditMatcher(definitions.values());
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

    public Collection<BanditDefinition> definitions() {
        return definitions.values();
    }

    public Optional<BanditDefinition> definition(@Nullable String id) {
        return Optional.ofNullable(id == null ? null : definitions.get(id));
    }

    public int skippedDefinitions() {
        return skippedDefinitions;
    }

    public int skippedRules() {
        return skippedRules;
    }

    public BanditMatcher matcher() {
        return matcher;
    }

    public static BanditDefinitions load(Path file) throws IOException {
        if (Files.size(file) > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("Bandit definitions are larger than " + MAX_FILE_BYTES + " bytes.");
        }

        try (InputStream in = Files.newInputStream(file)) {
            return parse(OM.readTree(in));
        }
    }

    public static BanditDefinitions parse(String json) {
        return parse(OM.readTree(json));
    }

    static BanditDefinitions parse(@Nullable JsonNode root) {
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("Bandit definitions are not a JSON object.");
        }

        if (root.path("format").asInt(0) != FORMAT) {
            throw new IllegalArgumentException("Bandit definitions are of a format this node does not know.");
        }

        JsonNode versionNode = root.path("version");
        if (!versionNode.isIntegralNumber() || versionNode.asLong() < 0) {
            throw new IllegalArgumentException("Bandit definitions have no valid version.");
        }

        JsonNode entries = root.path("definitions");
        if (!entries.isArray()) {
            throw new IllegalArgumentException("Bandit definitions have no list of definitions.");
        }

        Map<String, BanditDefinition> definitions = new LinkedHashMap<>();
        int skippedDefinitions = 0;
        int skippedRules = 0;

        for (JsonNode entry : entries) {
            String id = text(entry, "id", 64);
            String name = text(entry, "name", BanditRules.MAX_STRING_LENGTH);
            if (definitions.size() >= MAX_DEFINITIONS || id == null || !ID.matcher(id).matches() || name == null
                    || definitions.containsKey(id)) {
                skippedDefinitions++;
                continue;
            }

            BanditRules.Read rules = BanditRules.read(entry.path("rules"));
            skippedRules += rules.skipped();
            if (rules.rules().isEmpty()) {
                skippedDefinitions++;
                continue;
            }

            definitions.put(id, new BanditDefinition(
                    BanditSource.CONNECT,
                    id,
                    name,
                    text(entry, "description", BanditRules.MAX_DESCRIPTION_LENGTH),
                    level(entry),
                    rules.rules()
            ));
        }

        String versionHash = text(root, "version_hash", 64);
        if (versionHash == null || !VERSION_HASH.matcher(versionHash).matches()) {
            versionHash = Hashing.sha256().hashString(Long.toString(versionNode.asLong()), StandardCharsets.UTF_8)
                    .toString().substring(0, 12);
        }

        return new BanditDefinitions(
                versionNode.asLong(),
                versionHash,
                level(root),
                definitions,
                skippedDefinitions,
                skippedRules
        );
    }

    @Nullable
    private static String level(JsonNode node) {
        String level = text(node, "level", 32);
        return level != null && LEVEL.matcher(level).matches() ? level : null;
    }

    @Nullable
    private static String text(JsonNode node, String field, int maxLength) {
        JsonNode value = node.path(field);
        if (!value.isString()) {
            return null;
        }

        StringBuilder cleaned = new StringBuilder();
        value.asString().codePoints()
                .filter(c -> !Character.isISOControl(c) && Character.getType(c) != Character.FORMAT
                        && c != 0x2028 && c != 0x2029)
                .forEach(cleaned::appendCodePoint);

        String text = cleaned.toString().trim();
        return text.isEmpty() || text.length() > maxLength ? null : text;
    }

}
