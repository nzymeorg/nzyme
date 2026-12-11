package app.nzyme.core.rest.responses.floorplans;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.UUID;

@AutoValue
public abstract class TrilaterationTapResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("name")
    public abstract String name();

    @JsonProperty("floor_id")
    public abstract UUID floorId();

    @JsonProperty("x")
    public abstract double x();

    @JsonProperty("y")
    public abstract double y();

    @Schema(description = "When the tap was moved away from this position. Null if it is still there. A tap that was "
            + "moved during the time range is listed once for every position it recorded the source from.",
            nullable = true)
    @Nullable
    @JsonProperty("moved_at")
    public abstract DateTime movedAt();

    @Schema(description = "Average signal strength the tap recorded of the source in the time range, in dBm.")
    @JsonProperty("signal_strength")
    public abstract double signalStrength();

    @Schema(description = "Number of time buckets the tap recorded the source in.")
    @JsonProperty("buckets")
    public abstract int buckets();

    public static TrilaterationTapResponse create(UUID uuid, String name, UUID floorId, double x, double y,
                                                  @Nullable DateTime movedAt, double signalStrength, int buckets) {
        return builder()
                .uuid(uuid)
                .name(name)
                .floorId(floorId)
                .x(x)
                .y(y)
                .movedAt(movedAt)
                .signalStrength(signalStrength)
                .buckets(buckets)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_TrilaterationTapResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder name(String name);

        public abstract Builder floorId(UUID floorId);

        public abstract Builder x(double x);

        public abstract Builder y(double y);

        public abstract Builder movedAt(DateTime movedAt);

        public abstract Builder signalStrength(double signalStrength);

        public abstract Builder buckets(int buckets);

        public abstract TrilaterationTapResponse build();
    }

}
