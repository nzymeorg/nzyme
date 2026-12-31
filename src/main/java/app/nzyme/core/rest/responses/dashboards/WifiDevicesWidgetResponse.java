package app.nzyme.core.rest.responses.dashboards;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@AutoValue
public abstract class WifiDevicesWidgetResponse {

    @Schema(description = "BSSIDs that the taps in the scope of the dashboard recorded in its time window.")
    @JsonProperty("active_bssids")
    public abstract long activeBssids();

    @Schema(description = "How many BSSIDs the taps recognized as at least one device in the time window.")
    @JsonProperty("recognized_bssids")
    public abstract long recognizedBssids();

    @Schema(description = "How many BSSIDs the taps recognized as a device that is marked as a bandit. Bandit "
            + "detection settings and exclusions play no role.")
    @JsonProperty("bandit_bssids")
    public abstract long banditBssids();

    @Schema(description = "Number of different devices the BSSIDs were recognized as.")
    @JsonProperty("total_devices")
    public abstract long totalDevices();

    @Schema(description = "The devices with the most BSSIDs, bandits first, 30 at most.")
    @JsonProperty("devices")
    public abstract List<WifiDevicesWidgetDeviceResponse> devices();

    @Schema(description = "False while the node holds no WiFi device definitions.")
    @JsonProperty("definitions_available")
    public abstract boolean definitionsAvailable();

    @Schema(description = "The rows of devices stand for categories. On redacted screens, which do not name the "
            + "devices in range.")
    @JsonProperty("by_category")
    public abstract boolean byCategory();

    @Schema(description = "The same BSSIDs by the category of what they were recognized as. Screens that name no "
            + "devices get these as their rows.")
    @JsonProperty("categories")
    public abstract List<WifiDevicesWidgetDeviceResponse> categories();

    public static WifiDevicesWidgetResponse create(boolean definitionsAvailable,
                                                   boolean byCategory,
                                                   List<WifiDevicesWidgetDeviceResponse> categories,
                                                   long activeBssids,
                                                   long recognizedBssids,
                                                   long banditBssids,
                                                   long totalDevices,
                                                   List<WifiDevicesWidgetDeviceResponse> devices) {
        return builder()
                .definitionsAvailable(definitionsAvailable)
                .byCategory(byCategory)
                .categories(categories)
                .activeBssids(activeBssids)
                .recognizedBssids(recognizedBssids)
                .banditBssids(banditBssids)
                .totalDevices(totalDevices)
                .devices(devices)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_WifiDevicesWidgetResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder definitionsAvailable(boolean definitionsAvailable);
        public abstract Builder byCategory(boolean byCategory);
        public abstract Builder categories(List<WifiDevicesWidgetDeviceResponse> categories);
        public abstract Builder activeBssids(long activeBssids);
        public abstract Builder recognizedBssids(long recognizedBssids);
        public abstract Builder banditBssids(long banditBssids);
        public abstract Builder totalDevices(long totalDevices);
        public abstract Builder devices(List<WifiDevicesWidgetDeviceResponse> devices);

        public abstract WifiDevicesWidgetResponse build();
    }

}
