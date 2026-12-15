package app.nzyme.core.rest.responses.dashboards;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.List;

@AutoValue
public abstract class DevicesWidgetDeviceResponse {

    @JsonProperty("name")
    public abstract String name();

    @JsonProperty("category")
    public abstract String category();

    @Schema(description = "Assets in the scope and time window of the dashboard that are recognized as this device.")
    @JsonProperty("assets")
    public abstract long assets();

    @Schema(description = "How many of the assets count as vampires: the device is a vampire and no exclusion "
            + "keeps the asset from alerting.")
    @JsonProperty("vampire_assets")
    public abstract long vampireAssets();

    @Schema(description = "Hostnames or MAC addresses of up to 3 of the vampire assets. Not set on redacted "
            + "screens.")
    @JsonProperty("vampire_asset_names")
    @Nullable
    public abstract List<String> vampireAssetNames();

    public static DevicesWidgetDeviceResponse create(String name,
                                                     String category,
                                                     long assets,
                                                     long vampireAssets,
                                                     @Nullable List<String> vampireAssetNames) {
        return builder()
                .name(name)
                .category(category)
                .assets(assets)
                .vampireAssets(vampireAssets)
                .vampireAssetNames(vampireAssetNames)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DevicesWidgetDeviceResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder name(String name);
        public abstract Builder category(String category);
        public abstract Builder assets(long assets);
        public abstract Builder vampireAssets(long vampireAssets);
        public abstract Builder vampireAssetNames(@Nullable List<String> vampireAssetNames);

        public abstract DevicesWidgetDeviceResponse build();
    }

}
