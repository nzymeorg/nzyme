package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@AutoValue
public abstract class BanditDetectionListResponse {

    @JsonProperty("total")
    public abstract long total();

    @Schema(description = "The bandits with the most detections, up to 25.")
    @JsonProperty("bandits")
    public abstract List<BanditDetectionBanditCountResponse> bandits();

    @Schema(description = "Whether more bandits were detected than are listed.")
    @JsonProperty("more_bandits")
    public abstract boolean moreBandits();

    @JsonProperty("detections")
    public abstract List<BanditDetectionResponse> detections();

    @Schema(description = "The selected taps that hold the limit of detections of a bandit, up to 100. At such a "
            + "tap a new BSSID or device of the bandit takes the place of the detection that was not seen for the "
            + "longest time, and is not recorded while every detection was seen within the last hour.")
    @JsonProperty("limits_reached")
    public abstract List<BanditDetectionLimitResponse> limitsReached();

    public static BanditDetectionListResponse create(long total,
                                                     List<BanditDetectionBanditCountResponse> bandits,
                                                     boolean moreBandits,
                                                     List<BanditDetectionResponse> detections,
                                                     List<BanditDetectionLimitResponse> limitsReached) {
        return builder()
                .total(total)
                .bandits(bandits)
                .moreBandits(moreBandits)
                .detections(detections)
                .limitsReached(limitsReached)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditDetectionListResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder total(long total);

        public abstract Builder bandits(List<BanditDetectionBanditCountResponse> bandits);

        public abstract Builder moreBandits(boolean moreBandits);

        public abstract Builder detections(List<BanditDetectionResponse> detections);

        public abstract Builder limitsReached(List<BanditDetectionLimitResponse> limitsReached);

        public abstract BanditDetectionListResponse build();
    }

}
