package app.nzyme.core.rest.responses.locations;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

import java.util.List;

@AutoValue
public abstract class BuildingResponse {

    @JsonProperty("revision")
    public abstract long revision();

    @Nullable
    @JsonProperty("north")
    public abstract Float north();

    @JsonProperty("floors")
    public abstract List<BuildingFloorResponse> floors();

    @JsonProperty("infrastructure")
    public abstract List<InfrastructureResponse> infrastructure();

    @JsonProperty("connections")
    public abstract List<ConnectionResponse> connections();

    @JsonProperty("taps")
    public abstract List<BuildingTapResponse> taps();

    public static BuildingResponse create(long revision, @Nullable Float north, List<BuildingFloorResponse> floors, List<InfrastructureResponse> infrastructure, List<ConnectionResponse> connections, List<BuildingTapResponse> taps) {
        return builder()
                .revision(revision)
                .north(north)
                .floors(floors)
                .infrastructure(infrastructure)
                .connections(connections)
                .taps(taps)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BuildingResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder revision(long revision);

        public abstract Builder north(Float north);

        public abstract Builder floors(List<BuildingFloorResponse> floors);

        public abstract Builder infrastructure(List<InfrastructureResponse> infrastructure);

        public abstract Builder connections(List<ConnectionResponse> connections);

        public abstract Builder taps(List<BuildingTapResponse> taps);

        public abstract BuildingResponse build();
    }

}
