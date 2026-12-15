package app.nzyme.core.rest.responses.dashboards;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@AutoValue
public abstract class DevicesWidgetResponse {

    @Schema(description = "Assets that the taps in the scope of the dashboard recorded in its time window.")
    @JsonProperty("active_assets")
    public abstract long activeAssets();

    @Schema(description = "How many of the active assets are recognized as at least one device.")
    @JsonProperty("recognized_assets")
    public abstract long recognizedAssets();

    @Schema(description = "How many of the active assets are recognized as a vampire that no exclusion keeps "
            + "from alerting.")
    @JsonProperty("vampire_assets")
    public abstract long vampireAssets();

    @Schema(description = "True if more than 500 vampires are recognized. The vampire counts then cover the 500 "
            + "most recently recognized ones.")
    @JsonProperty("vampires_limited")
    public abstract boolean vampiresLimited();

    @Schema(description = "Number of different devices the active assets are recognized as.")
    @JsonProperty("total_devices")
    public abstract long totalDevices();

    @Schema(description = "The devices with the most assets, those with vampire assets first, 30 at most.")
    @JsonProperty("devices")
    public abstract List<DevicesWidgetDeviceResponse> devices();

    @JsonProperty("definitions_available")
    public abstract boolean definitionsAvailable();

    @Schema(description = "The rows of devices stand for categories. On redacted screens, which do not name the "
            + "devices of a network.")
    @JsonProperty("by_category")
    public abstract boolean byCategory();

    @Schema(description = "The same assets by the category of what they are recognized as. Screens that name no "
            + "devices get these as their rows.")
    @JsonProperty("categories")
    public abstract List<DevicesWidgetDeviceResponse> categories();

    public static DevicesWidgetResponse create(boolean definitionsAvailable,
                                               boolean byCategory,
                                               List<DevicesWidgetDeviceResponse> categories,
                                               long activeAssets,
                                               long recognizedAssets,
                                               long vampireAssets,
                                               boolean vampiresLimited,
                                               long totalDevices,
                                               List<DevicesWidgetDeviceResponse> devices) {
        return builder()
                .definitionsAvailable(definitionsAvailable)
                .byCategory(byCategory)
                .categories(categories)
                .activeAssets(activeAssets)
                .recognizedAssets(recognizedAssets)
                .vampireAssets(vampireAssets)
                .vampiresLimited(vampiresLimited)
                .totalDevices(totalDevices)
                .devices(devices)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DevicesWidgetResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder definitionsAvailable(boolean definitionsAvailable);
        public abstract Builder byCategory(boolean byCategory);
        public abstract Builder categories(List<DevicesWidgetDeviceResponse> categories);
        public abstract Builder activeAssets(long activeAssets);
        public abstract Builder recognizedAssets(long recognizedAssets);
        public abstract Builder vampireAssets(long vampireAssets);
        public abstract Builder vampiresLimited(boolean vampiresLimited);
        public abstract Builder totalDevices(long totalDevices);
        public abstract Builder devices(List<DevicesWidgetDeviceResponse> devices);

        public abstract DevicesWidgetResponse build();
    }

}
