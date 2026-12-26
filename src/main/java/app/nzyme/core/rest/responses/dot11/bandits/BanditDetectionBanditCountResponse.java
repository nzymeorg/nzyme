package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

@AutoValue
public abstract class BanditDetectionBanditCountResponse {

    @JsonProperty("bandit_source")
    public abstract String banditSource();

    @JsonProperty("bandit_source_title")
    public abstract String banditSourceTitle();

    @JsonProperty("bandit_id")
    public abstract String banditId();

    @JsonProperty("bandit_name")
    public abstract String banditName();

    @JsonProperty("detections")
    public abstract long detections();

    public static BanditDetectionBanditCountResponse create(String banditSource,
                                                            String banditSourceTitle,
                                                            String banditId,
                                                            String banditName,
                                                            long detections) {
        return builder()
                .banditSource(banditSource)
                .banditSourceTitle(banditSourceTitle)
                .banditId(banditId)
                .banditName(banditName)
                .detections(detections)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditDetectionBanditCountResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder banditSource(String banditSource);

        public abstract Builder banditSourceTitle(String banditSourceTitle);

        public abstract Builder banditId(String banditId);

        public abstract Builder banditName(String banditName);

        public abstract Builder detections(long detections);

        public abstract BanditDetectionBanditCountResponse build();
    }

}
