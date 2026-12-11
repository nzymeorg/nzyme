package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.UUID;

@Schema(description = "Attachment of a tap to the infrastructure of a building.")
@AutoValue
public abstract class TapAttachmentRequest {

    @Nullable
    public abstract String type();

    @Nullable
    public abstract UUID infrastructureId();

    @Nullable
    public abstract UUID connectionId();

    @JsonCreator
    public static TapAttachmentRequest create(@Schema(description = "MIRROR_PORT for a tap on the mirror port of a device, INLINE for a tap that sits on a connection.", requiredMode = Schema.RequiredMode.REQUIRED)
                                              @JsonProperty("type") String type,
                                              @Schema(description = "UUID of the device. Required for MIRROR_PORT.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                              @JsonProperty("infrastructure_id") UUID infrastructureId,
                                              @Schema(description = "UUID of the connection. Required for INLINE.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                              @JsonProperty("connection_id") UUID connectionId) {
        return builder()
                .type(type)
                .infrastructureId(infrastructureId)
                .connectionId(connectionId)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_TapAttachmentRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder type(String type);

        public abstract Builder infrastructureId(UUID infrastructureId);

        public abstract Builder connectionId(UUID connectionId);

        public abstract TapAttachmentRequest build();
    }

}
