package app.nzyme.core.rest.responses.locations;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

import java.util.UUID;

@AutoValue
public abstract class TapAttachmentResponse {

    @JsonProperty("type")
    public abstract String type();

    @Nullable
    @JsonProperty("infrastructure_id")
    public abstract UUID infrastructureId();

    @Nullable
    @JsonProperty("connection_id")
    public abstract UUID connectionId();

    public static TapAttachmentResponse create(String type, UUID infrastructureId, UUID connectionId) {
        return builder()
                .type(type)
                .infrastructureId(infrastructureId)
                .connectionId(connectionId)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_TapAttachmentResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder type(String type);

        public abstract Builder infrastructureId(UUID infrastructureId);

        public abstract Builder connectionId(UUID connectionId);

        public abstract TapAttachmentResponse build();
    }

}
