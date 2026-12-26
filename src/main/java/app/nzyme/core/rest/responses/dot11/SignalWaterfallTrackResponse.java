package app.nzyme.core.rest.responses.dot11;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class SignalWaterfallTrackResponse {

    @Schema(description = "First time the track was recorded.")
    @JsonProperty
    public abstract DateTime start();

    @Schema(description = "Last time the track was recorded. The track can have been away in between, see periods.")
    @JsonProperty
    public abstract DateTime end();

    @JsonProperty("centerline")
    public abstract int centerline();

    @JsonProperty("min_signal")
    public abstract int minSignal();

    @JsonProperty("max_signal")
    public abstract int maxSignal();

    @Schema(description = "If this track was recorded at the same time as another track for at least the "
            + "minimum duration of the track detector configuration.")
    @JsonProperty("simultaneous")
    public abstract boolean simultaneous();

    @Schema(description = "The times the track was recorded, in order. A signal that returns to a strength it had "
            + "before continues the track of that strength with a new period.")
    @JsonProperty("periods")
    public abstract List<SignalWaterfallTrackPeriodResponse> periods();

    public static SignalWaterfallTrackResponse create(DateTime start, DateTime end, int centerline, int minSignal, int maxSignal, boolean simultaneous, List<SignalWaterfallTrackPeriodResponse> periods) {
        return builder()
                .start(start)
                .end(end)
                .centerline(centerline)
                .minSignal(minSignal)
                .maxSignal(maxSignal)
                .simultaneous(simultaneous)
                .periods(periods)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_SignalWaterfallTrackResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder start(DateTime start);

        public abstract Builder end(DateTime end);

        public abstract Builder centerline(int centerline);

        public abstract Builder minSignal(int minSignal);

        public abstract Builder maxSignal(int maxSignal);

        public abstract Builder simultaneous(boolean simultaneous);

        public abstract Builder periods(List<SignalWaterfallTrackPeriodResponse> periods);

        public abstract SignalWaterfallTrackResponse build();
    }
}
