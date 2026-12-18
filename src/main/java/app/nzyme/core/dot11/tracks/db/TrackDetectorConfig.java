package app.nzyme.core.dot11.tracks.db;

import com.google.auto.value.AutoValue;

@AutoValue
public abstract class TrackDetectorConfig {

    public static final int FRAME_THRESHOLD_MINIMUM = 1;
    public static final int FRAME_THRESHOLD_MAXIMUM = 100;
    public static final int GAP_THRESHOLD_MINIMUM = 0;
    public static final int GAP_THRESHOLD_MAXIMUM = 50;
    public static final int MINIMUM_DURATION_MINIMUM = 1;
    public static final int MINIMUM_DURATION_MAXIMUM = 240;

    // Percent, not a number of frames.
    public abstract int frameThreshold();

    public abstract int gapThreshold();

    public abstract int minimumDuration();

    public boolean withinLimits() {
        return frameThreshold() >= FRAME_THRESHOLD_MINIMUM && frameThreshold() <= FRAME_THRESHOLD_MAXIMUM
                && gapThreshold() >= GAP_THRESHOLD_MINIMUM && gapThreshold() <= GAP_THRESHOLD_MAXIMUM
                && minimumDuration() >= MINIMUM_DURATION_MINIMUM && minimumDuration() <= MINIMUM_DURATION_MAXIMUM;
    }

    public static TrackDetectorConfig create(int frameThreshold, int gapThreshold, int minimumDuration) {
        return builder()
                .frameThreshold(frameThreshold)
                .gapThreshold(gapThreshold)
                .minimumDuration(minimumDuration)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_TrackDetectorConfig.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder frameThreshold(int frameThreshold);

        public abstract Builder gapThreshold(int gapThreshold);

        public abstract Builder minimumDuration(int minimumDuration);

        public abstract TrackDetectorConfig build();
    }
}
