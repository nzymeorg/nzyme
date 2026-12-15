package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class DeviceRecognitionExclusionImpactResponse {

    @JsonProperty("matching_assets")
    public abstract int matchingAssets();

    @JsonProperty("assets")
    public abstract List<DeviceRecognitionExclusionMatchedAssetResponse> assets();

    @JsonProperty("limited")
    public abstract boolean limited();

    @JsonProperty("checked_limit")
    public abstract int checkedLimit();

    public static DeviceRecognitionExclusionImpactResponse create(int matchingAssets, List<DeviceRecognitionExclusionMatchedAssetResponse> assets, boolean limited, int checkedLimit) {
        return builder()
                .matchingAssets(matchingAssets)
                .assets(assets)
                .limited(limited)
                .checkedLimit(checkedLimit)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceRecognitionExclusionImpactResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder matchingAssets(int matchingAssets);
        public abstract Builder assets(List<DeviceRecognitionExclusionMatchedAssetResponse> assets);
        public abstract Builder limited(boolean limited);
        public abstract Builder checkedLimit(int checkedLimit);
        public abstract DeviceRecognitionExclusionImpactResponse build();
    }
}
