package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;

@AutoValue
public abstract class BanditDetectionDetailsResponse {

    @JsonProperty("detection")
    public abstract BanditDetectionResponse detection();

    @Nullable
    @JsonProperty("bandit")
    public abstract BanditDefinitionResponse bandit();

    @JsonProperty("sightings")
    public abstract List<BanditSightingResponse> sightings();

    @Schema(description = "The devices that sent from the BSSID of the detection in the seven days before it was "
            + "last seen, told apart by the time they started, most recently seen first. Up to 50. Empty for a "
            + "detection of a device that names itself, and where the frames of the BSSID carry no usable "
            + "timestamps. Null when the list could not be built within the time limit.")
    @Nullable
    @JsonProperty("senders")
    public abstract List<BanditSenderResponse> senders();

    @Schema(description = "True when more senders were recorded than are listed. With forged timestamps a BSSID "
            + "has more clocks than are read, and the list then covers less than seven days.")
    @JsonProperty("more_senders")
    public abstract boolean moreSenders();

    @Schema(description = "Detections at other BSSIDs at which a sender of this detection was recorded: the same "
            + "clock in the same five minutes, which is likely the same device. Up to 25 detections, the "
            + "ones that were seen last. Only what the taps that the calling user can access "
            + "recorded. Null when the senders could not be listed or compared in time.")
    @Nullable
    @JsonProperty("same_sender_detections")
    public abstract List<BanditSameSenderDetectionResponse> sameSenderDetections();

    @Schema(description = "True when a sender was recorded at more other BSSIDs than are listed.")
    @JsonProperty("more_same_sender_detections")
    public abstract boolean moreSameSenderDetections();

    public static BanditDetectionDetailsResponse create(BanditDetectionResponse detection,
                                                        @Nullable BanditDefinitionResponse bandit,
                                                        List<BanditSightingResponse> sightings,
                                                        @Nullable List<BanditSenderResponse> senders,
                                                        boolean moreSenders,
                                                        @Nullable List<BanditSameSenderDetectionResponse> sameSenderDetections,
                                                        boolean moreSameSenderDetections) {
        return builder()
                .detection(detection)
                .bandit(bandit)
                .sightings(sightings)
                .senders(senders)
                .moreSenders(moreSenders)
                .sameSenderDetections(sameSenderDetections)
                .moreSameSenderDetections(moreSameSenderDetections)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditDetectionDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder detection(BanditDetectionResponse detection);

        public abstract Builder bandit(@Nullable BanditDefinitionResponse bandit);

        public abstract Builder sightings(List<BanditSightingResponse> sightings);

        public abstract Builder senders(@Nullable List<BanditSenderResponse> senders);

        public abstract Builder moreSenders(boolean moreSenders);

        public abstract Builder sameSenderDetections(@Nullable List<BanditSameSenderDetectionResponse> sameSenderDetections);

        public abstract Builder moreSameSenderDetections(boolean moreSameSenderDetections);

        public abstract BanditDetectionDetailsResponse build();
    }

}
