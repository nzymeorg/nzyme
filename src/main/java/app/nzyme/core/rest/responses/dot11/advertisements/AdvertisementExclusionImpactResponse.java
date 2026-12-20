package app.nzyme.core.rest.responses.dot11.advertisements;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

@AutoValue
public abstract class AdvertisementExclusionImpactResponse {

    @JsonProperty("applies_to")
    public abstract String appliesTo();

    @JsonProperty("matching_anomalies")
    public abstract long matchingAnomalies();

    @Nullable
    @JsonProperty("existing_exclusion")
    public abstract AdvertisementExclusionReferenceResponse existingExclusion();

    public static AdvertisementExclusionImpactResponse create(String appliesTo, long matchingAnomalies, @Nullable AdvertisementExclusionReferenceResponse existingExclusion) {
        return builder()
                .appliesTo(appliesTo)
                .matchingAnomalies(matchingAnomalies)
                .existingExclusion(existingExclusion)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementExclusionImpactResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder appliesTo(String appliesTo);

        public abstract Builder matchingAnomalies(long matchingAnomalies);

        public abstract Builder existingExclusion(@Nullable AdvertisementExclusionReferenceResponse existingExclusion);

        public abstract AdvertisementExclusionImpactResponse build();
    }

}
