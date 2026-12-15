package app.nzyme.core.assets.recognition;

import app.nzyme.core.assets.recognition.definitions.DeviceCategory;
import app.nzyme.core.assets.recognition.definitions.DeviceDefinition;
import app.nzyme.core.assets.recognition.definitions.DeviceDefinitions;
import app.nzyme.core.assets.recognition.definitions.Indicator;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.*;
import java.util.function.Predicate;

public final class RecognitionEngine {

    public static final int MAX_STORED_VALUE_LENGTH = 256;

    public record Hit(Indicator indicator, String value, @Nullable DateTime lastSeen) { }

    public record Match(DeviceDefinition definition, int score, List<Hit> hits, boolean conflicting) { }

    public record Result(List<Match> matches, Set<String> excluded, Set<String> superseded) { }

    private RecognitionEngine() { }

    public static Result evaluate(DeviceDefinitions catalog,
                                  AssetEvidence evidence,
                                  Predicate<DeviceDefinition> enabled,
                                  Predicate<DeviceDefinition> excluded) {
        boolean forwards = evidence.forwards();

        Map<String, Match> matches = new LinkedHashMap<>();
        Set<String> excludedIds = new HashSet<>();
        for (DeviceDefinition definition : catalog.definitions()) {
            if (!enabled.test(definition)) {
                continue;
            }

            Match match = score(definition, evidence, forwards);
            if (match == null) {
                continue;
            }

            if (excluded.test(definition)) {
                excludedIds.add(definition.id());
                continue;
            }

            matches.put(definition.id(), match);
        }

        Set<String> superseded = new HashSet<>();
        for (Match match : matches.values()) {
            for (DeviceDefinition ancestor : catalog.ancestors(match.definition().id())) {
                if (matches.containsKey(ancestor.id())) {
                    superseded.add(ancestor.id());
                }
            }
        }
        matches.keySet().removeAll(superseded);

        Map<String, Integer> perExclusiveCategory = new HashMap<>();
        for (Match match : matches.values()) {
            if (catalog.category(match.definition().categoryId()).map(DeviceCategory::exclusive).orElse(false)) {
                perExclusiveCategory.merge(match.definition().categoryId(), 1, Integer::sum);
            }
        }

        List<Match> result = new ArrayList<>(matches.size());
        for (Match match : matches.values()) {
            boolean conflicting = perExclusiveCategory.getOrDefault(match.definition().categoryId(), 0) > 1;
            result.add(conflicting ? new Match(match.definition(), match.score(), match.hits(), true) : match);
        }

        return new Result(result, excludedIds, superseded);
    }

    @Nullable
    static Match score(DeviceDefinition definition, AssetEvidence evidence, boolean forwards) {
        int score = 0;
        List<Hit> hits = new ArrayList<>();

        for (Indicator indicator : definition.indicators()) {
            Hit hit = forwards && indicator.observable().forwarded()
                    ? null : hit(indicator, evidence, definition.evidenceWindowDays());
            if (hit == null) {
                if (indicator.required()) {
                    return null;
                }
                continue;
            }

            score += indicator.weight();
            hits.add(hit);
        }

        return score >= definition.threshold() ? new Match(definition, score, hits, false) : null;
    }

    @Nullable
    private static Hit hit(Indicator indicator, AssetEvidence evidence, int windowDays) {
        Hit latest = null;
        for (AssetEvidence.Value value : evidence.values(indicator.observable())) {
            if (!evidence.seenWithin(value.lastSeen(), windowDays) || indicator.matching(value.value()) == null) {
                continue;
            }

            if (value.lastSeen() == null) {
                return new Hit(indicator, shortened(value.display()), null);
            }

            if (latest == null || value.lastSeen().isAfter(latest.lastSeen())) {
                latest = new Hit(indicator, shortened(value.display()), value.lastSeen());
            }
        }

        return latest;
    }

    private static String shortened(String value) {
        return value.length() > MAX_STORED_VALUE_LENGTH ? value.substring(0, MAX_STORED_VALUE_LENGTH) : value;
    }

}
