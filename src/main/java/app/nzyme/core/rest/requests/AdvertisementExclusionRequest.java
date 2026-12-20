package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@Schema(description = "Body for creating, updating or previewing an advertisement exclusion. Exactly one of BSSID "
        + "and fingerprint is required.")
@AutoValue
public abstract class AdvertisementExclusionRequest {

    @Nullable
    public abstract String name();

    @Nullable
    public abstract String description();

    @Nullable
    public abstract Boolean enabled();

    @Nullable
    public abstract String bssid();

    @Nullable
    public abstract String fingerprint();

    @JsonCreator
    public static AdvertisementExclusionRequest create(@Schema(description = "Name of the exclusion. Required when creating or updating, ignored for previews.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                       @JsonProperty("name") String name,
                                                       @Schema(description = "Optional description of why the exclusion exists.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                       @JsonProperty("description") String description,
                                                       @Schema(description = "Whether the exclusion is active. Defaults to true.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                       @JsonProperty("enabled") Boolean enabled,
                                                       @Schema(description = "BSSID like AA:BB:CC:DD:EE:FF that the Multiple SSIDs detection leaves out.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                       @JsonProperty("bssid") String bssid,
                                                       @Schema(description = "Fingerprint, 64 hexadecimal characters, that the Beacon Swarm detection leaves out.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                       @JsonProperty("fingerprint") String fingerprint) {
        return builder()
                .name(name)
                .description(description)
                .enabled(enabled)
                .bssid(bssid)
                .fingerprint(fingerprint)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementExclusionRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder name(String name);
        public abstract Builder description(String description);
        public abstract Builder enabled(Boolean enabled);
        public abstract Builder bssid(String bssid);
        public abstract Builder fingerprint(String fingerprint);
        public abstract AdvertisementExclusionRequest build();
    }
}
