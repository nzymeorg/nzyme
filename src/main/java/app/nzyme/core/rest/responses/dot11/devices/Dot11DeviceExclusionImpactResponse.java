package app.nzyme.core.rest.responses.dot11.devices;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@AutoValue
public abstract class Dot11DeviceExclusionImpactResponse {

    @Schema(description = "Number of recorded recognitions that match, at the taps the calling user can access.")
    @JsonProperty("matching_recognitions")
    public abstract long matchingRecognitions();

    @Nullable
    @Schema(description = "The exclusion of the tenant with the same device definition and BSSID, if there is one.")
    @JsonProperty("existing_exclusion")
    public abstract Dot11DeviceExclusionReferenceResponse existingExclusion();

    public static Dot11DeviceExclusionImpactResponse create(long matchingRecognitions,
                                                            @Nullable Dot11DeviceExclusionReferenceResponse existingExclusion) {
        return builder()
                .matchingRecognitions(matchingRecognitions)
                .existingExclusion(existingExclusion)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11DeviceExclusionImpactResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder matchingRecognitions(long matchingRecognitions);

        public abstract Builder existingExclusion(@Nullable Dot11DeviceExclusionReferenceResponse existingExclusion);

        public abstract Dot11DeviceExclusionImpactResponse build();
    }

}
