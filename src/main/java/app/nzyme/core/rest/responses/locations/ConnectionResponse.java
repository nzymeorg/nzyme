package app.nzyme.core.rest.responses.locations;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

import java.util.UUID;

@AutoValue
public abstract class ConnectionResponse {

    @JsonProperty("id")
    public abstract UUID id();

    @JsonProperty("infrastructure_a_id")
    public abstract UUID infrastructureAId();

    @JsonProperty("infrastructure_b_id")
    public abstract UUID infrastructureBId();

    @Nullable
    @JsonProperty("speed_mbps")
    public abstract Integer speedMbps();

    public static ConnectionResponse create(UUID id, UUID infrastructureAId, UUID infrastructureBId, Integer speedMbps) {
        return builder()
                .id(id)
                .infrastructureAId(infrastructureAId)
                .infrastructureBId(infrastructureBId)
                .speedMbps(speedMbps)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_ConnectionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(UUID id);

        public abstract Builder infrastructureAId(UUID infrastructureAId);

        public abstract Builder infrastructureBId(UUID infrastructureBId);

        public abstract Builder speedMbps(Integer speedMbps);

        public abstract ConnectionResponse build();
    }

}
