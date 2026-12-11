package app.nzyme.core.rest.responses.floorplans;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

@AutoValue
public abstract class TrilaterationPositionResponse {

    @JsonProperty("floor_id")
    public abstract UUID floorId();

    @Schema(description = "Position on the floor in meters.")
    @JsonProperty("x")
    public abstract double x();

    @Schema(description = "Position on the floor in meters.")
    @JsonProperty("y")
    public abstract double y();

    @Schema(description = "Distance in meters within which the source is expected around the position, from how "
            + "well the recorded signal strengths narrow it down. It is no guarantee.")
    @JsonProperty("accuracy")
    public abstract double accuracy();

    @Schema(description = "False if the position is outside of what is drawn of the floor.")
    @JsonProperty("inside_plan")
    public abstract boolean insidePlan();

    @Schema(description = "Number of taps the position was calculated from.")
    @JsonProperty("taps")
    public abstract int taps();

    public static TrilaterationPositionResponse create(UUID floorId, double x, double y, double accuracy,
                                                       boolean insidePlan, int taps) {
        return builder()
                .floorId(floorId)
                .x(x)
                .y(y)
                .accuracy(accuracy)
                .insidePlan(insidePlan)
                .taps(taps)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_TrilaterationPositionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder floorId(UUID floorId);

        public abstract Builder x(double x);

        public abstract Builder y(double y);

        public abstract Builder accuracy(double accuracy);

        public abstract Builder insidePlan(boolean insidePlan);

        public abstract Builder taps(int taps);

        public abstract TrilaterationPositionResponse build();
    }

}
