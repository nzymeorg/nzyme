package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.List;

@Schema(description = "Body for saving the building of a location: all floors with their layouts, the infrastructure devices, the connections and the placement of taps.")
@AutoValue
public abstract class BuildingRequest {

    @Nullable
    public abstract Long revision();

    @Nullable
    public abstract Float north();

    @Nullable
    public abstract List<BuildingFloorRequest> floors();

    @Nullable
    public abstract List<BuildingInfrastructureRequest> infrastructure();

    @Nullable
    public abstract List<BuildingConnectionRequest> connections();

    @Nullable
    public abstract List<BuildingTapRequest> taps();

    @JsonCreator
    public static BuildingRequest create(@Schema(description = "Revision of the building that the changes are based on, as returned when the building was read.", requiredMode = Schema.RequiredMode.REQUIRED)
                                         @JsonProperty("revision") Long revision,
                                         @Schema(description = "Direction of north on the floor plans, in degrees clockwise from their upper edge. Leave empty if it is not known.", nullable = true)
                                         @JsonProperty("north") Float north,
                                         @Schema(description = "All floors of the location. Floors that are not listed are deleted.", requiredMode = Schema.RequiredMode.REQUIRED)
                                         @JsonProperty("floors") List<BuildingFloorRequest> floors,
                                         @Schema(description = "All infrastructure devices of the location. Devices that are not listed are deleted.", requiredMode = Schema.RequiredMode.REQUIRED)
                                         @JsonProperty("infrastructure") List<BuildingInfrastructureRequest> infrastructure,
                                         @Schema(description = "All connections of the location. Connections that are not listed are deleted.", requiredMode = Schema.RequiredMode.REQUIRED)
                                         @JsonProperty("connections") List<BuildingConnectionRequest> connections,
                                         @Schema(description = "Placement of taps. Taps that are not listed stay as they are.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                         @JsonProperty("taps") List<BuildingTapRequest> taps) {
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
        return new AutoValue_BuildingRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder revision(Long revision);

        public abstract Builder north(Float north);

        public abstract Builder floors(List<BuildingFloorRequest> floors);

        public abstract Builder infrastructure(List<BuildingInfrastructureRequest> infrastructure);

        public abstract Builder connections(List<BuildingConnectionRequest> connections);

        public abstract Builder taps(List<BuildingTapRequest> taps);

        public abstract BuildingRequest build();
    }

}
