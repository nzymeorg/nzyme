package app.nzyme.core.rest.responses.floorplans;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

@AutoValue
public abstract class TrilaterationFloorLikelihoodResponse {

    @JsonProperty("floor_id")
    public abstract UUID floorId();

    @Schema(description = "Edge length of a cell in meters.")
    @JsonProperty("cell_size")
    public abstract double cellSize();

    @Schema(description = "Share of the time range the source is likely to have been on this floor, from 0 to 1.")
    @JsonProperty("share")
    public abstract double share();

    @Schema(description = "Cells of the floor the source was likely in, each as the X and Y coordinate of its "
            + "center in meters and its likelihood from 0 to 1, relative to the most likely cell of all floors. "
            + "Cells below 0.01 are left out.")
    @JsonProperty("cells")
    public abstract List<double[]> cells();

    public static TrilaterationFloorLikelihoodResponse create(UUID floorId, double cellSize, double share,
                                                              List<double[]> cells) {
        return builder()
                .floorId(floorId)
                .cellSize(cellSize)
                .share(share)
                .cells(cells)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_TrilaterationFloorLikelihoodResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder floorId(UUID floorId);

        public abstract Builder cellSize(double cellSize);

        public abstract Builder share(double share);

        public abstract Builder cells(List<double[]> cells);

        public abstract TrilaterationFloorLikelihoodResponse build();
    }

}
