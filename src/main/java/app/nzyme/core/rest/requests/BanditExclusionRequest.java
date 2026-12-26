package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@Schema(description = "Body for creating or updating a bandit exclusion. At least one of bandit, BSSID, SSID, fingerprint and device ID is required. A bandit is named by its source and id.")
@AutoValue
public abstract class BanditExclusionRequest {

    @Nullable
    public abstract String name();

    @Nullable
    public abstract String description();

    @Nullable
    public abstract Boolean enabled();

    @Nullable
    public abstract String banditSource();

    @Nullable
    public abstract String banditId();

    @Nullable
    public abstract String bssid();

    @Nullable
    public abstract String ssid();

    @Nullable
    public abstract String fingerprint();

    @Nullable
    public abstract String deviceId();

    @JsonCreator
    public static BanditExclusionRequest create(@Schema(description = "Name of the exclusion.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                @JsonProperty("name") String name,
                                                @Schema(description = "Optional description of why the exclusion exists.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                @JsonProperty("description") String description,
                                                @Schema(description = "Whether the exclusion is active. Defaults to true.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                @JsonProperty("enabled") Boolean enabled,
                                                @Schema(description = "Source of the bandit the exclusion is for, CONNECT or CUSTOM. Omit together with the id for an exclusion that applies to all bandits.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                @JsonProperty("bandit_source") String banditSource,
                                                @Schema(description = "Id of the bandit the exclusion is for: the id of a bandit from Nzyme Connect or the UUID of a custom bandit.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                @JsonProperty("bandit_id") String banditId,
                                                @Schema(description = "BSSID like AA:BB:CC:DD:EE:FF that is not recorded as a bandit.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                @JsonProperty("bssid") String bssid,
                                                @Schema(description = "SSID that is not recorded as a bandit when a BSSID advertises it, exactly as advertised.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                @JsonProperty("ssid") String ssid,
                                                @Schema(description = "Fingerprint of any resolution, 64 hexadecimal characters, that is not recorded as a bandit.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                @JsonProperty("fingerprint") String fingerprint,
                                                @Schema(description = "ID that a device names itself with, like the identity of a Pwnagotchi, that is not recorded as a bandit. Compared without regard to case, at most 128 characters.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                @JsonProperty("device_id") String deviceId) {
        return builder()
                .name(name)
                .description(description)
                .enabled(enabled)
                .banditSource(banditSource)
                .banditId(banditId)
                .bssid(bssid)
                .ssid(ssid)
                .fingerprint(fingerprint)
                .deviceId(deviceId)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditExclusionRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder name(String name);

        public abstract Builder description(String description);

        public abstract Builder enabled(Boolean enabled);

        public abstract Builder banditSource(String banditSource);

        public abstract Builder banditId(String banditId);

        public abstract Builder bssid(String bssid);

        public abstract Builder ssid(String ssid);

        public abstract Builder fingerprint(String fingerprint);

        public abstract Builder deviceId(String deviceId);

        public abstract BanditExclusionRequest build();
    }

}
