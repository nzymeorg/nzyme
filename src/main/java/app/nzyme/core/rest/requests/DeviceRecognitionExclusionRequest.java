package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.UUID;

@Schema(description = "Body for creating, updating or previewing a device recognition exclusion. At least one of "
        + "MAC address or vendor prefix, network and segment is required, and an asset has to match all that are "
        + "set. The definitions and categories are optional and limit the exclusion to those devices.")
@AutoValue
public abstract class DeviceRecognitionExclusionRequest {

    @Nullable
    public abstract String name();

    @Nullable
    public abstract String description();

    @Nullable
    public abstract Boolean enabled();

    @Nullable
    public abstract String effect();

    @Nullable
    public abstract String mac();

    @Nullable
    public abstract String addressCidr();

    @Nullable
    public abstract UUID segmentUuid();

    @Nullable
    public abstract List<String> definitionIds();

    @Nullable
    public abstract List<String> categoryIds();

    @JsonCreator
    public static DeviceRecognitionExclusionRequest create(@Schema(description = "Name of the exclusion. Required when creating or updating, ignored for previews.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                           @JsonProperty("name") String name,
                                                           @Schema(description = "Optional description of why the exclusion exists.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                           @JsonProperty("description") String description,
                                                           @Schema(description = "Whether the exclusion is active. Defaults to true.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                           @JsonProperty("enabled") Boolean enabled,
                                                           @Schema(description = "What the exclusion prevents: RECOGNITION (matching assets are not recognized as the device) or ALERT (matching assets are recognized, but raise no alert for a known-bad device).", requiredMode = Schema.RequiredMode.REQUIRED)
                                                           @JsonProperty("effect") String effect,
                                                           @Schema(description = "Full MAC address like AA:BB:CC:DD:EE:FF, or a vendor prefix like AA:BB:CC that covers every device of that vendor.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                           @JsonProperty("mac") String mac,
                                                           @Schema(description = "IP address or CIDR network like 10.0.0.0/8 or 2001:db8::/32. Covers assets that recently used an address in it.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                           @JsonProperty("address_cidr") String addressCidr,
                                                           @Schema(description = "UUID of a segment of the tenant. Covers assets that recently used an address in it.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                           @JsonProperty("segment_uuid") UUID segmentUuid,
                                                           @Schema(description = "IDs of the device definitions the exclusion is limited to. A definition covers the definitions below it. If this and category_ids are empty or omitted, the exclusion covers all definitions.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                           @JsonProperty("definition_ids") List<String> definitionIds,
                                                           @Schema(description = "IDs of the device categories the exclusion is limited to. If this and definition_ids are empty or omitted, the exclusion covers all definitions.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                           @JsonProperty("category_ids") List<String> categoryIds) {
        return builder()
                .name(name)
                .description(description)
                .enabled(enabled)
                .effect(effect)
                .mac(mac)
                .addressCidr(addressCidr)
                .segmentUuid(segmentUuid)
                .definitionIds(definitionIds)
                .categoryIds(categoryIds)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceRecognitionExclusionRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder name(String name);
        public abstract Builder description(String description);
        public abstract Builder enabled(Boolean enabled);
        public abstract Builder effect(String effect);
        public abstract Builder mac(String mac);
        public abstract Builder addressCidr(String addressCidr);
        public abstract Builder segmentUuid(UUID segmentUuid);
        public abstract Builder definitionIds(List<String> definitionIds);
        public abstract Builder categoryIds(List<String> categoryIds);
        public abstract DeviceRecognitionExclusionRequest build();
    }
}
