package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.List;

@Schema(description = "A shape of a floor layout.")
@AutoValue
public abstract class FloorShapeRequest {

    @Nullable
    public abstract String kind();

    @Nullable
    public abstract String outdoorType();

    @Nullable
    public abstract String name();

    @Nullable
    public abstract Float pathLossExponent();

    @Nullable
    public abstract List<double[]> points();

    @Nullable
    public abstract String roomUse();

    @Nullable
    public abstract String color();

    @Nullable
    public abstract String landmarkType();

    @JsonCreator
    public static FloorShapeRequest create(@Schema(description = "OUTLINE, ROOM, STAIRCASE, ELEVATOR, RISER, WALL, DOOR, OUTDOOR, STREET, PROPERTY_LINE, NEIGHBOR or LANDMARK. Walls and property lines are open lines, a door is a line of two points, a landmark is one point, everything else is a closed polygon.", requiredMode = Schema.RequiredMode.REQUIRED)
                                           @JsonProperty("kind") String kind,
                                           @Schema(description = "Type of an outdoor area: YARD, PARKING_LOT, ROOF, BALCONY, TERRACE or OTHER. Required for the kind OUTDOOR.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                           @JsonProperty("outdoor_type") String outdoorType,
                                           @Schema(description = "Name of the shape. Up to 128 characters.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                           @JsonProperty("name") String name,
                                           @Schema(description = "Path loss exponent of an outdoor area. Between 1.0 and 10.0. Defaults to 2.0.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                           @JsonProperty("path_loss_exponent") Float pathLossExponent,
                                           @Schema(description = "Corners of the shape as [x, y] pairs in meters. Up to 200.", requiredMode = Schema.RequiredMode.REQUIRED)
                                           @JsonProperty("points") List<double[]> points,
                                           @Schema(description = "What a room is used for: PUBLIC_AREA, OFFICE, MEETING_ROOM, GUEST_ROOM, LIVING_SPACE, SERVER_ROOM, UTILITY_ROOM, CORRIDOR, STORAGE or OTHER. Only for the kind ROOM.", nullable = true)
                                           @JsonProperty("room_use") String roomUse,
                                           @Schema(description = "Color of a room. Only for the kind ROOM.", example = "#1d30d7", nullable = true)
                                           @JsonProperty("color") String color,
                                           @Schema(description = "Type of a landmark: TREE, GATE, SIGN or OTHER. Required for the kind LANDMARK.", nullable = true)
                                           @JsonProperty("landmark_type") String landmarkType) {
        return builder()
                .kind(kind)
                .outdoorType(outdoorType)
                .name(name)
                .pathLossExponent(pathLossExponent)
                .points(points)
                .roomUse(roomUse)
                .color(color)
                .landmarkType(landmarkType)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FloorShapeRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder kind(String kind);

        public abstract Builder outdoorType(String outdoorType);

        public abstract Builder name(String name);

        public abstract Builder pathLossExponent(Float pathLossExponent);

        public abstract Builder points(List<double[]> points);

        public abstract Builder roomUse(String roomUse);

        public abstract Builder color(String color);

        public abstract Builder landmarkType(String landmarkType);

        public abstract FloorShapeRequest build();
    }

}
