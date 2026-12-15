package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

@AutoValue
public abstract class DeviceCategoryResponse {

    @JsonProperty("id")
    public abstract String id();

    @JsonProperty("name")
    public abstract String name();

    @Nullable
    @JsonProperty("description")
    public abstract String description();

    @JsonProperty("exclusive")
    public abstract boolean exclusive();

    @JsonProperty("definitions")
    public abstract int definitions();

    @JsonProperty("vampires")
    public abstract int vampires();

    @JsonProperty("recognition_enabled")
    public abstract boolean recognitionEnabled();

    @JsonProperty("recognized_assets")
    public abstract long recognizedAssets();

    @JsonProperty("alerting")
    public abstract DeviceAlertingResponse alerting();

    public static DeviceCategoryResponse create(String id, String name, String description, boolean exclusive, int definitions, int vampires, boolean recognitionEnabled, long recognizedAssets, DeviceAlertingResponse alerting) {
        return builder()
                .id(id)
                .name(name)
                .description(description)
                .exclusive(exclusive)
                .definitions(definitions)
                .vampires(vampires)
                .recognitionEnabled(recognitionEnabled)
                .recognizedAssets(recognizedAssets)
                .alerting(alerting)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceCategoryResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(String id);
        public abstract Builder name(String name);
        public abstract Builder description(String description);
        public abstract Builder exclusive(boolean exclusive);
        public abstract Builder definitions(int definitions);
        public abstract Builder vampires(int vampires);
        public abstract Builder recognitionEnabled(boolean recognitionEnabled);
        public abstract Builder recognizedAssets(long recognizedAssets);
        public abstract Builder alerting(DeviceAlertingResponse alerting);
        public abstract DeviceCategoryResponse build();
    }

}
