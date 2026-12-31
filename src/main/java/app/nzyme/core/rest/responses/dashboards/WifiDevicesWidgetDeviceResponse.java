package app.nzyme.core.rest.responses.dashboards;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.List;

@AutoValue
public abstract class WifiDevicesWidgetDeviceResponse {

    @JsonProperty("name")
    public abstract String name();

    @Schema(description = "Empty for a device without a category.")
    @JsonProperty("category")
    public abstract String category();

    @Schema(description = "BSSIDs that the taps in the scope of the dashboard recognized as this device in its "
            + "time window.")
    @JsonProperty("bssids")
    public abstract long bssids();

    @Schema(description = "How many of the BSSIDs were recognized as a device that is marked as a bandit. For a "
            + "device, all of them or none.")
    @JsonProperty("bandit_bssids")
    public abstract long banditBssids();

    @Schema(description = "Up to 3 of the BSSIDs of a bandit, the most recently recognized ones first. Not set "
            + "for other devices and on redacted screens.")
    @JsonProperty("bandit_bssid_addresses")
    @Nullable
    public abstract List<String> banditBssidAddresses();

    public static WifiDevicesWidgetDeviceResponse create(String name,
                                                         String category,
                                                         long bssids,
                                                         long banditBssids,
                                                         @Nullable List<String> banditBssidAddresses) {
        return builder()
                .name(name)
                .category(category)
                .bssids(bssids)
                .banditBssids(banditBssids)
                .banditBssidAddresses(banditBssidAddresses)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_WifiDevicesWidgetDeviceResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder name(String name);
        public abstract Builder category(String category);
        public abstract Builder bssids(long bssids);
        public abstract Builder banditBssids(long banditBssids);
        public abstract Builder banditBssidAddresses(@Nullable List<String> banditBssidAddresses);

        public abstract WifiDevicesWidgetDeviceResponse build();
    }

}
