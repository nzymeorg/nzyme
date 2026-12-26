package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class BanditRuleOptionsResponse {

    @JsonProperty("observables")
    public abstract List<BanditObservableResponse> observables();

    @JsonProperty("max_rules")
    public abstract int maxRules();

    @JsonProperty("max_conditions")
    public abstract int maxConditions();

    @JsonProperty("max_values")
    public abstract int maxValues();

    @JsonProperty("max_value_length")
    public abstract int maxValueLength();

    @JsonProperty("max_description_length")
    public abstract int maxDescriptionLength();

    @JsonProperty("max_custom_bandits")
    public abstract int maxCustomBandits();

    public static BanditRuleOptionsResponse create(List<BanditObservableResponse> observables,
                                                   int maxRules,
                                                   int maxConditions,
                                                   int maxValues,
                                                   int maxValueLength,
                                                   int maxDescriptionLength,
                                                   int maxCustomBandits) {
        return builder()
                .observables(observables)
                .maxRules(maxRules)
                .maxConditions(maxConditions)
                .maxValues(maxValues)
                .maxValueLength(maxValueLength)
                .maxDescriptionLength(maxDescriptionLength)
                .maxCustomBandits(maxCustomBandits)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditRuleOptionsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder observables(List<BanditObservableResponse> observables);

        public abstract Builder maxRules(int maxRules);

        public abstract Builder maxConditions(int maxConditions);

        public abstract Builder maxValues(int maxValues);

        public abstract Builder maxValueLength(int maxValueLength);

        public abstract Builder maxDescriptionLength(int maxDescriptionLength);

        public abstract Builder maxCustomBandits(int maxCustomBandits);

        public abstract BanditRuleOptionsResponse build();
    }

}
