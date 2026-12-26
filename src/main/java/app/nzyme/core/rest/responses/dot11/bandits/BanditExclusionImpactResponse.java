package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Which recorded detections an exclusion applies to.")
@AutoValue
public abstract class BanditExclusionImpactResponse {

    @Schema(description = "Detections that the taps the calling user can access recorded and that the exclusion "
            + "matches. They are the detections that name the exclusion in excluded_by, and applying the exclusion "
            + "deletes them. For a disabled exclusion, the detections that it would match once it is enabled.")
    @JsonProperty("matching_detections")
    public abstract int matchingDetections();

    @Schema(description = "The matching detections that were seen last. Limited to 25 entries.")
    @JsonProperty("detections")
    public abstract List<BanditExclusionMatchedDetectionResponse> detections();

    public static BanditExclusionImpactResponse create(int matchingDetections,
                                                       List<BanditExclusionMatchedDetectionResponse> detections) {
        return builder()
                .matchingDetections(matchingDetections)
                .detections(detections)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditExclusionImpactResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder matchingDetections(int matchingDetections);

        public abstract Builder detections(List<BanditExclusionMatchedDetectionResponse> detections);

        public abstract BanditExclusionImpactResponse build();
    }

}
