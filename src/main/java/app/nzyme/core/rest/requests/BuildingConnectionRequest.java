package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.UUID;

@Schema(description = "A physical connection between two infrastructure devices of a building.")
@AutoValue
public abstract class BuildingConnectionRequest {

    @Nullable
    public abstract UUID id();

    @Nullable
    public abstract UUID infrastructureAId();

    @Nullable
    public abstract UUID infrastructureBId();

    @Nullable
    public abstract Integer speedMbps();

    @JsonCreator
    public static BuildingConnectionRequest create(@Schema(description = "UUID of the connection. A UUID that is not known yet creates a connection with it.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                   @JsonProperty("id") UUID id,
                                                   @Schema(description = "UUID of the first device.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                   @JsonProperty("infrastructure_a_id") UUID infrastructureAId,
                                                   @Schema(description = "UUID of the second device.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                   @JsonProperty("infrastructure_b_id") UUID infrastructureBId,
                                                   @Schema(description = "Speed of the connection in Mbit/s.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                   @JsonProperty("speed_mbps") Integer speedMbps) {
        return builder()
                .id(id)
                .infrastructureAId(infrastructureAId)
                .infrastructureBId(infrastructureBId)
                .speedMbps(speedMbps)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BuildingConnectionRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(UUID id);

        public abstract Builder infrastructureAId(UUID infrastructureAId);

        public abstract Builder infrastructureBId(UUID infrastructureBId);

        public abstract Builder speedMbps(Integer speedMbps);

        public abstract BuildingConnectionRequest build();
    }

}
