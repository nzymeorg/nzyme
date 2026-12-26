package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

import java.util.UUID;

@AutoValue
public abstract class BanditExclusionMatchedDetectionResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("bandit_name")
    public abstract String banditName();

    @JsonProperty("bssid")
    public abstract String bssid();

    @Nullable
    @JsonProperty("device_name")
    public abstract String deviceName();

    public static BanditExclusionMatchedDetectionResponse create(UUID uuid,
                                                                 String banditName,
                                                                 String bssid,
                                                                 @Nullable String deviceName) {
        return builder()
                .uuid(uuid)
                .banditName(banditName)
                .bssid(bssid)
                .deviceName(deviceName)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditExclusionMatchedDetectionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder banditName(String banditName);

        public abstract Builder bssid(String bssid);

        public abstract Builder deviceName(@Nullable String deviceName);

        public abstract BanditExclusionMatchedDetectionResponse build();
    }

}
