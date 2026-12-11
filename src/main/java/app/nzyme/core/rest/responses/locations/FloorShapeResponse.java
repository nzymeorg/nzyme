package app.nzyme.core.rest.responses.locations;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.UUID;

@AutoValue
public abstract class FloorShapeResponse {

    @JsonProperty("id")
    public abstract UUID id();

    @JsonProperty("kind")
    public abstract String kind();

    @Nullable
    @JsonProperty("outdoor_type")
    public abstract String outdoorType();

    @Nullable
    @JsonProperty("name")
    public abstract String name();

    @JsonProperty("closed")
    public abstract boolean closed();

    @Nullable
    @JsonProperty("path_loss_exponent")
    public abstract Float pathLossExponent();

    @JsonProperty("points")
    public abstract List<double[]> points();

    @Nullable
    @JsonProperty("room_use")
    public abstract String roomUse();

    @Nullable
    @JsonProperty("color")
    public abstract String color();

    @Nullable
    @JsonProperty("landmark_type")
    public abstract String landmarkType();

    public static FloorShapeResponse create(UUID id, String kind, String outdoorType, String name, boolean closed, Float pathLossExponent, List<double[]> points, String roomUse, String color, String landmarkType) {
        return builder()
                .id(id)
                .kind(kind)
                .outdoorType(outdoorType)
                .name(name)
                .closed(closed)
                .pathLossExponent(pathLossExponent)
                .points(points)
                .roomUse(roomUse)
                .color(color)
                .landmarkType(landmarkType)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FloorShapeResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(UUID id);

        public abstract Builder kind(String kind);

        public abstract Builder outdoorType(String outdoorType);

        public abstract Builder name(String name);

        public abstract Builder closed(boolean closed);

        public abstract Builder pathLossExponent(Float pathLossExponent);

        public abstract Builder points(List<double[]> points);

        public abstract Builder roomUse(String roomUse);

        public abstract Builder color(String color);

        public abstract Builder landmarkType(String landmarkType);

        public abstract FloorShapeResponse build();
    }

}
