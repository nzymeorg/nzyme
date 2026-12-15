package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import java.util.List;

@AutoValue
public abstract class DeviceAlertingResponse {

    @JsonProperty("enabled")
    public abstract boolean enabled();

    @JsonProperty("scope")
    public abstract String scope();

    @JsonProperty("segments")
    public abstract List<DeviceSegmentReferenceResponse> segments();

    @JsonProperty("inherited")
    public abstract boolean inherited();

    @Nullable
    @JsonProperty("own_setting")
    public abstract Boolean ownSetting();

    public static DeviceAlertingResponse create(boolean enabled, String scope, List<DeviceSegmentReferenceResponse> segments, boolean inherited, Boolean ownSetting) {
        return builder()
                .enabled(enabled)
                .scope(scope)
                .segments(segments)
                .inherited(inherited)
                .ownSetting(ownSetting)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceAlertingResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder enabled(boolean enabled);
        public abstract Builder scope(String scope);
        public abstract Builder segments(List<DeviceSegmentReferenceResponse> segments);
        public abstract Builder inherited(boolean inherited);
        public abstract Builder ownSetting(Boolean ownSetting);
        public abstract DeviceAlertingResponse build();
    }

}
