package app.nzyme.core.dot11.bandits;

import jakarta.annotation.Nullable;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

// The same rules Nzyme Connect holds its definitions to.
public class BanditRules {

    public static final int MAX_RULES = 128;
    public static final int MAX_CONDITIONS = 8;
    public static final int MAX_VALUES = 256;
    public static final int MAX_STRING_LENGTH = 256;

    public static final int MAX_VALUES_PER_BANDIT = 8192;
    public static final int MAX_PATTERNS_PER_BANDIT = 512;
    public static final int MAX_CUSTOM_VALUES = 50_000;
    public static final int MAX_CUSTOM_PATTERNS = 2000;

    public record Size(int values, int patterns) {

        public Size plus(Size other) {
            return new Size(values + other.values, patterns + other.patterns);
        }

    }

    public static Size size(List<BanditRule> rules) {
        int values = 0;
        int patterns = 0;
        for (BanditRule rule : rules) {
            for (BanditCondition condition : rule.conditions()) {
                values += condition.values().size();
                if (condition.match() != BanditMatchType.EQUALS) {
                    patterns += condition.values().size();
                }
            }
        }

        return new Size(values, patterns);
    }
    public static final int MAX_DESCRIPTION_LENGTH = 2000;

    private static final Pattern RULE_ID = Pattern.compile("^[a-z0-9][a-z0-9._-]{0,63}$");
    private static final Pattern FINGERPRINT = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern BSSID = Pattern.compile("^[0-9A-F]{2}(:[0-9A-F]{2}){5}$");
    private static final Pattern BSSID_PART = Pattern.compile("^[0-9A-F]{2}(:[0-9A-F]{2}){0,4}$");
    private static final Pattern BSSID_GLOB = Pattern.compile("^[0-9A-F:*?]+$");
    private static final Pattern ONLY_WILDCARDS = Pattern.compile("^\\*+$");

    private static final ObjectMapper OM = JsonMapper.builder().build();

    public record Read(List<BanditRule> rules, int skipped) { }

    public static String serialize(List<BanditRule> rules) {
        return OM.writeValueAsString(rules);
    }

    public static Read read(@Nullable JsonNode node) {
        List<BanditRule> rules = new ArrayList<>();
        int skipped = 0;

        if (node != null && node.isArray()) {
            Set<String> ids = new HashSet<>();
            for (JsonNode entry : node) {
                if (rules.size() >= MAX_RULES) {
                    skipped++;
                    continue;
                }

                BanditRule rule;
                try {
                    rule = OM.treeToValue(entry, BanditRule.class);
                } catch (Exception e) {
                    skipped++;
                    continue;
                }

                if (rule == null || validate(rule).isPresent() || !ids.add(rule.id())) {
                    skipped++;
                    continue;
                }

                rules.add(rule);
            }
        }

        return new Read(List.copyOf(rules), skipped);
    }

    public static Read read(@Nullable String json) {
        if (json == null || json.isBlank()) {
            return new Read(List.of(), 0);
        }

        try {
            return read(OM.readTree(json));
        } catch (Exception e) {
            return new Read(List.of(), 1);
        }
    }

    public static List<BanditRule> parse(String json) {
        return OM.readValue(json, new TypeReference<>() { });
    }

    public static Optional<String> validate(@Nullable List<BanditRule> rules) {
        if (rules == null || rules.isEmpty()) {
            return Optional.of("At least one rule is required.");
        }

        if (rules.size() > MAX_RULES) {
            return Optional.of("A bandit cannot have more than " + MAX_RULES + " rules.");
        }

        Set<String> ids = new HashSet<>();
        for (BanditRule rule : rules) {
            if (rule == null) {
                return Optional.of("A rule is empty.");
            }

            Optional<String> error = validate(rule);
            if (error.isPresent()) {
                return error;
            }

            if (!ids.add(rule.id())) {
                return Optional.of("The rule ID \"" + rule.id() + "\" is used twice.");
            }
        }

        Size size = size(rules);
        if (size.values() > MAX_VALUES_PER_BANDIT) {
            return Optional.of("A bandit cannot have more than " + MAX_VALUES_PER_BANDIT + " values in all of its "
                    + "rules.");
        }

        if (size.patterns() > MAX_PATTERNS_PER_BANDIT) {
            return Optional.of("A bandit cannot have more than " + MAX_PATTERNS_PER_BANDIT + " values in "
                    + "conditions with a match type other than \"" + BanditMatchType.EQUALS.title() + "\".");
        }

        return Optional.empty();
    }

    private static Optional<String> validate(BanditRule rule) {
        if (rule.id() == null || !RULE_ID.matcher(rule.id()).matches()) {
            return Optional.of("The ID of a rule is 1 to 64 characters of a-z, 0-9, dot, dash and underscore.");
        }

        String label = "Rule \"" + rule.id() + "\"";

        if (rule.description() != null && rule.description().length() > MAX_DESCRIPTION_LENGTH) {
            return Optional.of("The description of " + label + " is longer than " + MAX_DESCRIPTION_LENGTH
                    + " characters.");
        }

        if (rule.description() != null && hasControlCharacters(rule.description())) {
            return Optional.of("The description of " + label + " contains control characters.");
        }

        List<BanditCondition> conditions = rule.conditions();
        if (conditions == null || conditions.isEmpty()) {
            return Optional.of(label + " has no conditions.");
        }

        if (conditions.size() > MAX_CONDITIONS) {
            return Optional.of(label + " has more than " + MAX_CONDITIONS + " conditions.");
        }

        boolean positive = false;
        for (int i = 0; i < conditions.size(); i++) {
            BanditCondition condition = conditions.get(i);
            if (condition == null) {
                return Optional.of("Condition " + (i + 1) + " of rule \"" + rule.id() + "\" is empty.");
            }

            Optional<String> error = validate(condition, "Condition " + (i + 1) + " of rule \"" + rule.id() + "\"");
            if (error.isPresent()) {
                return error;
            }

            positive |= !condition.negate();
        }

        if (!positive) {
            return Optional.of(label + " needs at least one condition that is not negated.");
        }

        return Optional.empty();
    }

    // PostgreSQL refuses a NUL in jsonb, and the rules are stored as jsonb.
    private static boolean hasControlCharacters(String text) {
        return text.chars().anyMatch(Character::isISOControl);
    }

    private static Optional<String> validate(BanditCondition condition, String label) {
        BanditObservable observable = condition.observable();
        if (observable == null) {
            return Optional.of(label + " has no known observable.");
        }

        BanditMatchType match = condition.match();
        if (match == null) {
            return Optional.of(label + " has no known match type.");
        }

        if (!observable.matchTypes().contains(match)) {
            return Optional.of(label + ": \"" + match.title() + "\" is not possible for " + observable.title() + ".");
        }

        List<String> values = condition.values();
        if (values == null || values.isEmpty()) {
            return Optional.of(label + " has no values.");
        }

        if (values.size() > MAX_VALUES) {
            return Optional.of(label + " has more than " + MAX_VALUES + " values.");
        }

        Set<String> seen = new HashSet<>();
        for (String value : values) {
            if (value == null || value.isBlank() || value.length() > MAX_STRING_LENGTH) {
                return Optional.of(label + " has an empty value or one longer than " + MAX_STRING_LENGTH
                        + " characters.");
            }

            if (hasControlCharacters(value)) {
                return Optional.of(label + " has a value with control characters.");
            }

            if (!seen.add(value.toLowerCase(Locale.ROOT))) {
                return Optional.of(label + " has the value \"" + value + "\" twice.");
            }

            Optional<String> error = valueError(observable, match, value);
            if (error.isPresent()) {
                return Optional.of(label + ": " + error.get());
            }
        }

        return Optional.empty();
    }

    private static Optional<String> valueError(BanditObservable observable, BanditMatchType match, String value) {
        if (observable.fixedValues() != null && !observable.fixedValues().contains(value)) {
            return Optional.of("\"" + value + "\" is none of " + String.join(", ", observable.fixedValues()) + ".");
        }

        if (observable.isFingerprint() && !FINGERPRINT.matcher(value).matches()) {
            return Optional.of("\"" + value + "\" is not a fingerprint of 64 hexadecimal characters.");
        }

        if (match == BanditMatchType.REGEX) {
            return BanditRegex.error(value);
        }

        if (match == BanditMatchType.GLOB && ONLY_WILDCARDS.matcher(value).matches()) {
            return Optional.of("\"" + value + "\" matches everything.");
        }

        if (observable == BanditObservable.BSSID) {
            if (match == BanditMatchType.EQUALS && !BSSID.matcher(value).matches()) {
                return Optional.of("\"" + value + "\" is not a BSSID like 00:13:37:A5:12:9C.");
            }

            if ((match == BanditMatchType.PREFIX || match == BanditMatchType.SUFFIX)
                    && !BSSID_PART.matcher(value).matches()) {
                return Optional.of("\"" + value + "\" is not one to five whole bytes of a BSSID like 00:13:37.");
            }

            if (match == BanditMatchType.GLOB && !BSSID_GLOB.matcher(value).matches()) {
                return Optional.of("\"" + value + "\" is no pattern of a BSSID like 00:13:37:*.");
            }
        }

        return Optional.empty();
    }

    // Run before validate().
    public static List<BanditRule> normalize(@Nullable List<BanditRule> rules) {
        List<BanditRule> result = new ArrayList<>();
        if (rules == null) {
            return result;
        }

        for (BanditRule rule : rules) {
            if (rule == null) {
                result.add(null);
                continue;
            }

            List<BanditCondition> conditions = new ArrayList<>();
            if (rule.conditions() != null) {
                for (BanditCondition condition : rule.conditions()) {
                    if (condition == null) {
                        conditions.add(null);
                        continue;
                    }

                    List<String> values = new ArrayList<>();
                    if (condition.values() != null) {
                        for (String value : condition.values()) {
                            values.add(value == null ? null
                                    : normalize(condition.observable(), condition.match(), value.trim()));
                        }
                    }

                    conditions.add(new BanditCondition(condition.observable(), condition.match(), values,
                            condition.negate()));
                }
            }

            String description = rule.description() == null || rule.description().isBlank()
                    ? null : rule.description().trim();
            result.add(new BanditRule(rule.id() == null ? null : rule.id().trim(), description, conditions));
        }

        return result;
    }

    private static String normalize(@Nullable BanditObservable observable,
                                    @Nullable BanditMatchType match,
                                    String value) {
        if (observable == null || match == null || match == BanditMatchType.REGEX) {
            return value;
        }

        if (observable.isFingerprint() || observable.fixedValues() != null) {
            return value.toLowerCase(Locale.ROOT);
        }

        if (observable == BanditObservable.BSSID) {
            String upper = value.toUpperCase(Locale.ROOT);
            if (match == BanditMatchType.GLOB) {
                return upper;
            }

            String digits = upper.replaceAll("[:.-]", "");
            if (!digits.matches("^([0-9A-F]{2})+$")) {
                return upper;
            }

            return String.join(":", digits.split("(?<=\\G..)"));
        }

        return value;
    }

}
