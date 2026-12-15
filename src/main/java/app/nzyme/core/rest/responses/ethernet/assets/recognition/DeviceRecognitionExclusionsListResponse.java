package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class DeviceRecognitionExclusionsListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("exclusions")
    public abstract List<DeviceRecognitionExclusionResponse> exclusions();

    public static DeviceRecognitionExclusionsListResponse create(long total, List<DeviceRecognitionExclusionResponse> exclusions) {
        return builder()
                .total(total)
                .exclusions(exclusions)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceRecognitionExclusionsListResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder total(long total);
        public abstract Builder exclusions(List<DeviceRecognitionExclusionResponse> exclusions);
        public abstract DeviceRecognitionExclusionsListResponse build();
    }
}
