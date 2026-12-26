package app.nzyme.core.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

// Immutable once built, so one instance serves all report handlers.
public class BanditMatcher {

    private static final Logger LOG = LogManager.getLogger(BanditMatcher.class);

    private static final int[] BSSID_PREFIX_LENGTHS = { 2, 5, 8, 11, 14 };

    public record Evidence(@JsonProperty("observable") String observable,
                           @JsonProperty("match") String match,
                           @JsonProperty("value") String value,
                           @JsonProperty("observed") String observed) { }

    public record Match(BanditDefinition definition, BanditRule rule, List<Evidence> evidence) { }

    private record Observed(String original, String lower) { }

    private interface ValueMatcher {
        boolean matches(Observed observed);
    }

    private record Value(String original, ValueMatcher matcher) { }

    private record CompiledCondition(BanditCondition condition, Map<String, String> equalValues, List<Value> values) { }

    private record CompiledRule(BanditDefinition definition, int definitionIndex, int ruleIndex, BanditRule rule,
                                List<CompiledCondition> conditions) { }

    private final Map<BanditObservable, Map<String, List<CompiledRule>>> byValue = new EnumMap<>(BanditObservable.class);
    private final Map<String, List<CompiledRule>> byBssidPrefix = new HashMap<>();
    private final List<CompiledRule> always = new ArrayList<>();

    private final Set<BanditObservable> observables = EnumSet.noneOf(BanditObservable.class);
    private final Set<String> reported = ConcurrentHashMap.newKeySet();
    private final int definitionCount;

    public BanditMatcher(Collection<BanditDefinition> definitions) {
        int definitionIndex = 0;
        for (BanditDefinition definition : definitions) {
            int ruleIndex = 0;
            for (BanditRule rule : definition.rules()) {
                List<CompiledCondition> conditions = new ArrayList<>();
                for (BanditCondition condition : rule.conditions()) {
                    conditions.add(compile(condition));
                    observables.add(condition.observable());
                }

                index(new CompiledRule(definition, definitionIndex, ruleIndex++, rule, conditions));
            }
            definitionIndex++;
        }

        this.definitionCount = definitionIndex;
    }

    public boolean isEmpty() {
        return definitionCount == 0;
    }

    public int definitionCount() {
        return definitionCount;
    }

    public boolean uses(BanditObservable observable) {
        return observables.contains(observable);
    }

    private void index(CompiledRule rule) {
        for (CompiledCondition c : rule.conditions()) {
            if (!c.condition().negate() && c.condition().match() == BanditMatchType.EQUALS) {
                Map<String, List<CompiledRule>> values =
                        byValue.computeIfAbsent(c.condition().observable(), o -> new HashMap<>());
                c.equalValues().keySet().forEach(v -> values.computeIfAbsent(v, k -> new ArrayList<>()).add(rule));
                return;
            }
        }

        for (CompiledCondition c : rule.conditions()) {
            if (!c.condition().negate() && c.condition().match() == BanditMatchType.PREFIX
                    && c.condition().observable() == BanditObservable.BSSID) {
                for (String value : c.condition().values()) {
                    byBssidPrefix.computeIfAbsent(value.toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(rule);
                }
                return;
            }
        }

        always.add(rule);
    }

    public static class OutOfTimeException extends RuntimeException {
        OutOfTimeException() {
            super("Matching took too long.", null, false, false);
        }
    }

    private static final class Deadline {

        private final long atNanos;
        private int comparisons = 0;

        private Deadline(long atNanos) {
            this.atNanos = atNanos;
        }

        private void compared() {
            if ((++comparisons & 31) == 0 && System.nanoTime() - atNanos > 0) {
                throw new OutOfTimeException();
            }
        }

    }

    public List<Match> match(BanditObservation observation, long deadlineNanos) throws OutOfTimeException {
        if (definitionCount == 0) {
            return List.of();
        }

        Deadline deadline = new Deadline(deadlineNanos);

        Map<BanditObservable, List<Observed>> observed = new EnumMap<>(BanditObservable.class);
        for (BanditObservable observable : BanditObservable.values()) {
            List<Observed> values = new ArrayList<>();
            for (String value : observation.values(observable)) {
                if (value != null && !value.isEmpty()) {
                    values.add(new Observed(value, value.toLowerCase(Locale.ROOT)));
                }
            }
            observed.put(observable, values);
        }

        Set<CompiledRule> candidates = new LinkedHashSet<>(always);
        byValue.forEach((observable, rules) -> {
            for (Observed value : observed.get(observable)) {
                List<CompiledRule> found = rules.get(value.lower());
                if (found != null) {
                    candidates.addAll(found);
                }
            }
        });

        if (!byBssidPrefix.isEmpty()) {
            String bssid = observation.bssid().toLowerCase(Locale.ROOT);
            for (int length : BSSID_PREFIX_LENGTHS) {
                if (bssid.length() > length) {
                    List<CompiledRule> found = byBssidPrefix.get(bssid.substring(0, length));
                    if (found != null) {
                        candidates.addAll(found);
                    }
                }
            }
        }

        Map<Integer, Match> matches = new TreeMap<>();
        Map<Integer, Integer> matchedRule = new HashMap<>();
        for (CompiledRule rule : candidates) {
            Integer earlier = matchedRule.get(rule.definitionIndex());
            if (earlier != null && earlier < rule.ruleIndex()) {
                continue;
            }

            List<Evidence> evidence = evaluate(rule, observed, deadline);
            if (evidence != null) {
                matchedRule.put(rule.definitionIndex(), rule.ruleIndex());
                matches.put(rule.definitionIndex(), new Match(rule.definition(), rule.rule(), evidence));
            }
        }

        return List.copyOf(matches.values());
    }

    @Nullable
    private List<Evidence> evaluate(CompiledRule rule,
                                    Map<BanditObservable, List<Observed>> observed,
                                    Deadline deadline) {
        List<Evidence> evidence = new ArrayList<>();

        for (CompiledCondition c : rule.conditions()) {
            Evidence found = null;
            try {
                found = find(c, observed.get(c.condition().observable()), deadline);
            } catch (BanditRegex.BudgetExceededException e) {
                if (reported.add(rule.definition().source() + ":" + rule.definition().id() + ":" + rule.rule().id())) {
                    LOG.warn("A regular expression of rule [{}] of bandit definition [{}] ({}) took too many "
                                    + "steps and counts as not matching.",
                            rule.rule().id(), rule.definition().id(), rule.definition().source());
                }

                // Also for a negated condition: an expression that could not be run proves nothing.
                return null;
            }

            if (c.condition().negate() == (found != null)) {
                return null;
            }

            if (found != null) {
                evidence.add(found);
            }
        }

        return evidence;
    }

    @Nullable
    private static Evidence find(CompiledCondition c, List<Observed> observed, Deadline deadline) {
        for (Observed value : observed) {
            deadline.compared();

            String equal = c.equalValues().get(value.lower());
            if (equal != null) {
                return evidence(c, equal, value);
            }

            for (Value candidate : c.values()) {
                deadline.compared();

                if (candidate.matcher().matches(value)) {
                    return evidence(c, candidate.original(), value);
                }
            }
        }

        return null;
    }

    private static Evidence evidence(CompiledCondition c, String value, Observed observed) {
        return new Evidence(c.condition().observable().key(), c.condition().match().key(), value, observed.original());
    }

    private static CompiledCondition compile(BanditCondition condition) {
        Map<String, String> equalValues = new HashMap<>();
        List<Value> values = new ArrayList<>();

        for (String value : condition.values()) {
            String lower = value.toLowerCase(Locale.ROOT);
            switch (condition.match()) {
                case EQUALS -> equalValues.put(lower, value);
                case PREFIX -> values.add(new Value(value, observed -> observed.lower().startsWith(lower)));
                case SUFFIX -> values.add(new Value(value, observed -> observed.lower().endsWith(lower)));
                case CONTAINS -> values.add(new Value(value, observed -> observed.lower().contains(lower)));
                case GLOB -> values.add(new Value(value, observed -> glob(lower, observed.lower())));
                case REGEX -> {
                    BanditRegex regex = BanditRegex.compile(value);
                    values.add(new Value(value, observed -> regex.find(observed.original())));
                }
            }
        }

        return new CompiledCondition(condition, equalValues, values);
    }

    static boolean glob(String pattern, String text) {
        int p = 0;
        int t = 0;
        int star = -1;
        int resume = 0;

        while (t < text.length()) {
            if (p < pattern.length() && (pattern.charAt(p) == '?' || pattern.charAt(p) == text.charAt(t))) {
                p++;
                t++;
            } else if (p < pattern.length() && pattern.charAt(p) == '*') {
                star = p++;
                resume = t;
            } else if (star >= 0) {
                p = star + 1;
                t = ++resume;
            } else {
                return false;
            }
        }

        while (p < pattern.length() && pattern.charAt(p) == '*') {
            p++;
        }

        return p == pattern.length();
    }

}
