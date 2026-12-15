package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

@AutoValue
public abstract class DeviceDefinitionResponse {

    @JsonProperty("id")
    public abstract String id();

    @JsonProperty("name")
    public abstract String name();

    @JsonProperty("category")
    public abstract DeviceReferenceResponse category();

    @Nullable
    @JsonProperty("vendor")
    public abstract String vendor();

    @Nullable
    @JsonProperty("parent")
    public abstract DeviceReferenceResponse parent();

    @Nullable
    @JsonProperty("description")
    public abstract String description();

    @JsonProperty("vampire")
    public abstract boolean vampire();

    @Nullable
    @JsonProperty("vampire_reason")
    public abstract String vampireReason();

    @JsonProperty("enabled")
    public abstract boolean enabled();

    @JsonProperty("category_enabled")
    public abstract boolean categoryEnabled();

    @JsonProperty("recognized_assets")
    public abstract long recognizedAssets();

    @JsonProperty("alerting")
    public abstract DeviceAlertingResponse alerting();

    public static DeviceDefinitionResponse create(String id, String name, DeviceReferenceResponse category, String vendor, DeviceReferenceResponse parent, String description, boolean vampire, String vampireReason, boolean enabled, boolean categoryEnabled, long recognizedAssets, DeviceAlertingResponse alerting) {
        return builder()
                .id(id)
                .name(name)
                .category(category)
                .vendor(vendor)
                .parent(parent)
                .description(description)
                .vampire(vampire)
                .vampireReason(vampireReason)
                .enabled(enabled)
                .categoryEnabled(categoryEnabled)
                .recognizedAssets(recognizedAssets)
                .alerting(alerting)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceDefinitionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(String id);
        public abstract Builder name(String name);
        public abstract Builder category(DeviceReferenceResponse category);
        public abstract Builder vendor(String vendor);
        public abstract Builder parent(DeviceReferenceResponse parent);
        public abstract Builder description(String description);
        public abstract Builder vampire(boolean vampire);
        public abstract Builder vampireReason(String vampireReason);
        public abstract Builder enabled(boolean enabled);
        public abstract Builder categoryEnabled(boolean categoryEnabled);
        public abstract Builder recognizedAssets(long recognizedAssets);
        public abstract Builder alerting(DeviceAlertingResponse alerting);
        public abstract DeviceDefinitionResponse build();
    }

}
