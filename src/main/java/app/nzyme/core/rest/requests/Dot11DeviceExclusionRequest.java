package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@Schema(description = "Body for creating, updating or previewing a WiFi device recognition exclusion. A device "
        + "definition, a BSSID or both are required.")
@AutoValue
public abstract class Dot11DeviceExclusionRequest {

    @Nullable
    public abstract String name();

    @Nullable
    public abstract String description();

    @Nullable
    public abstract Boolean enabled();

    @Nullable
    public abstract String definitionId();

    @Nullable
    public abstract String bssid();

    @JsonCreator
    public static Dot11DeviceExclusionRequest create(@Schema(description = "Name of the exclusion. Required when creating or updating, ignored for previews.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                     @JsonProperty("name") String name,
                                                     @Schema(description = "Optional description of why the exclusion exists.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                     @JsonProperty("description") String description,
                                                     @Schema(description = "Whether the exclusion is active. Defaults to true.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                     @JsonProperty("enabled") Boolean enabled,
                                                     @Schema(description = "ID of the device definition that is not recognized. Without it, the BSSID is not recognized as any device.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                     @JsonProperty("definition_id") String definitionId,
                                                     @Schema(description = "BSSID like AA:BB:CC:DD:EE:FF that is not recognized. Without it, no BSSID is recognized as the device.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                     @JsonProperty("bssid") String bssid) {
        return builder()
                .name(name)
                .description(description)
                .enabled(enabled)
                .definitionId(definitionId)
                .bssid(bssid)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11DeviceExclusionRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder name(String name);
        public abstract Builder description(String description);
        public abstract Builder enabled(Boolean enabled);
        public abstract Builder definitionId(String definitionId);
        public abstract Builder bssid(String bssid);
        public abstract Dot11DeviceExclusionRequest build();
    }
}
