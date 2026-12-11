package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.UUID;

@Schema(description = "A floor of a building.")
@AutoValue
public abstract class BuildingFloorRequest {

    @Nullable
    public abstract UUID id();

    @Nullable
    public abstract Long number();

    @Nullable
    public abstract String name();

    @Nullable
    public abstract Float ceilingHeight();

    @Nullable
    public abstract Float pathLossExponent();

    @Nullable
    public abstract UUID layoutFloorId();

    @Nullable
    public abstract List<FloorShapeRequest> shapes();

    @JsonCreator
    public static BuildingFloorRequest create(@Schema(description = "UUID of the floor. A UUID that is not known yet creates a floor with it.", requiredMode = Schema.RequiredMode.REQUIRED)
                                              @JsonProperty("id") UUID id,
                                              @Schema(description = "Number of the floor. Between -100 and 1000 and unique within the location.", requiredMode = Schema.RequiredMode.REQUIRED)
                                              @JsonProperty("number") Long number,
                                              @Schema(description = "Name of the floor. Up to 128 characters. The floor is named after its number if omitted.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                              @JsonProperty("name") String name,
                                              @Schema(description = "Height of the floor in meters, from this floor to the next. Between 1.5 and 30. Defaults to 3.0.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                              @JsonProperty("ceiling_height") Float ceilingHeight,
                                              @Schema(description = "Path loss exponent used for signal based positioning on this floor. Between 1.0 and 10.0. Defaults to 3.0.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                              @JsonProperty("path_loss_exponent") Float pathLossExponent,
                                              @Schema(description = "UUID of the floor whose layout this floor is drawn with. That floor must have a layout of its own.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                              @JsonProperty("layout_floor_id") UUID layoutFloorId,
                                              @Schema(description = "Outlines, rooms, staircases, walls and outdoor areas of the floor. Up to 500. Ignored for a floor that is drawn with the layout of another floor.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                              @JsonProperty("shapes") List<FloorShapeRequest> shapes) {
        return builder()
                .id(id)
                .number(number)
                .name(name)
                .ceilingHeight(ceilingHeight)
                .pathLossExponent(pathLossExponent)
                .layoutFloorId(layoutFloorId)
                .shapes(shapes)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BuildingFloorRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(UUID id);

        public abstract Builder number(Long number);

        public abstract Builder name(String name);

        public abstract Builder ceilingHeight(Float ceilingHeight);

        public abstract Builder pathLossExponent(Float pathLossExponent);

        public abstract Builder layoutFloorId(UUID layoutFloorId);

        public abstract Builder shapes(List<FloorShapeRequest> shapes);

        public abstract BuildingFloorRequest build();
    }

}
