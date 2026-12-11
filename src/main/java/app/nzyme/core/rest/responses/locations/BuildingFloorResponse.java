package app.nzyme.core.rest.responses.locations;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;
import java.util.UUID;

@AutoValue
public abstract class BuildingFloorResponse {

    @JsonProperty("id")
    public abstract UUID id();

    @JsonProperty("number")
    public abstract long number();

    @Nullable
    @JsonProperty("name")
    public abstract String name();

    @JsonProperty("ceiling_height")
    public abstract float ceilingHeight();

    @JsonProperty("path_loss_exponent")
    public abstract float pathLossExponent();

    @Nullable
    @JsonProperty("layout_floor_id")
    public abstract UUID layoutFloorId();

    @JsonProperty("shapes")
    public abstract List<FloorShapeResponse> shapes();

    @JsonProperty("created_at")
    public abstract DateTime createdAt();

    @JsonProperty("updated_at")
    public abstract DateTime updatedAt();

    public static BuildingFloorResponse create(UUID id, long number, String name, float ceilingHeight, float pathLossExponent, UUID layoutFloorId, List<FloorShapeResponse> shapes, DateTime createdAt, DateTime updatedAt) {
        return builder()
                .id(id)
                .number(number)
                .name(name)
                .ceilingHeight(ceilingHeight)
                .pathLossExponent(pathLossExponent)
                .layoutFloorId(layoutFloorId)
                .shapes(shapes)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BuildingFloorResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(UUID id);

        public abstract Builder number(long number);

        public abstract Builder name(String name);

        public abstract Builder ceilingHeight(float ceilingHeight);

        public abstract Builder pathLossExponent(float pathLossExponent);

        public abstract Builder layoutFloorId(UUID layoutFloorId);

        public abstract Builder shapes(List<FloorShapeResponse> shapes);

        public abstract Builder createdAt(DateTime createdAt);

        public abstract Builder updatedAt(DateTime updatedAt);

        public abstract BuildingFloorResponse build();
    }

}
