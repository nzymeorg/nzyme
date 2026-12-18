package app.nzyme.core.rest.responses.dot11.monitoring;

import app.nzyme.core.dot11.tracks.db.TrackDetectorConfig;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

@AutoValue
public abstract class SignalTrackConfigurationResponse {

    @Schema(description = "Share of the frames of the most frequent signal strength that a signal strength needs "
            + "to be part of a track, in percent.")
    @JsonProperty("frame_threshold")
    public abstract int frameThreshold();

    @JsonProperty("frame_threshold_default")
    public abstract int frameThresholdDefault();

    @Schema(description = "Number of dBm without signal that may lie inside of a track. Signals that are further "
            + "apart form separate tracks.")
    @JsonProperty("gap_threshold")
    public abstract int gapThreshold();

    @JsonProperty("gap_threshold_default")
    public abstract int gapThresholdDefault();

    @Schema(description = "Minutes a track must be recorded for to count, and minutes two tracks must be recorded "
            + "at the same time for to raise an alert.")
    @JsonProperty("minimum_duration")
    public abstract int minimumDuration();

    @JsonProperty("minimum_duration_default")
    public abstract int minimumDurationDefault();

    public static SignalTrackConfigurationResponse create(TrackDetectorConfig config, TrackDetectorConfig defaults) {
        return new AutoValue_SignalTrackConfigurationResponse(
                config.frameThreshold(),
                defaults.frameThreshold(),
                config.gapThreshold(),
                defaults.gapThreshold(),
                config.minimumDuration(),
                defaults.minimumDuration()
        );
    }

}
