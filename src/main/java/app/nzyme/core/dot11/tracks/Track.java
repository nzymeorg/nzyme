package app.nzyme.core.dot11.tracks;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class Track {

    @JsonProperty
    public abstract DateTime start();

    @JsonProperty
    public abstract DateTime end();

    @JsonProperty("centerline")
    public abstract int centerline();

    @JsonProperty("min_signal")
    public abstract int minSignal();

    @JsonProperty("max_signal")
    public abstract int maxSignal();

    @JsonProperty("simultaneous")
    public abstract boolean simultaneous();

    public abstract List<TrackPeriod> periods();

    public static Track create(DateTime start, DateTime end, int centerline, int minSignal, int maxSignal, boolean simultaneous, List<TrackPeriod> periods) {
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
        return new AutoValue_Track.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder start(DateTime start);

        public abstract Builder end(DateTime end);

        public abstract Builder centerline(int centerline);

        public abstract Builder minSignal(int minSignal);

        public abstract Builder maxSignal(int maxSignal);

        public abstract Builder simultaneous(boolean simultaneous);

        public abstract Builder periods(List<TrackPeriod> periods);

        public abstract Track build();
    }
}
