package app.nzyme.core.rest.requests;

import app.nzyme.core.dot11.tracks.db.TrackDetectorConfig;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@Schema(description = "Body for updating the signal track monitor configuration of a monitored WiFi network.")
@AutoValue
public abstract class UpdateSignalTrackNetworkMonitorConfiguration {

    @Min(TrackDetectorConfig.FRAME_THRESHOLD_MINIMUM)
    @Max(TrackDetectorConfig.FRAME_THRESHOLD_MAXIMUM)
    public abstract int frameThreshold();

    @Min(TrackDetectorConfig.GAP_THRESHOLD_MINIMUM)
    @Max(TrackDetectorConfig.GAP_THRESHOLD_MAXIMUM)
    public abstract int gapThreshold();

    @Min(TrackDetectorConfig.MINIMUM_DURATION_MINIMUM)
    @Max(TrackDetectorConfig.MINIMUM_DURATION_MAXIMUM)
    public abstract int minimumDuration();

    @JsonCreator
    public static UpdateSignalTrackNetworkMonitorConfiguration create(@Schema(description = "Share of the frames of the most frequent signal strength that a signal strength needs to be part of a track, in percent. Between 1 and 100.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                                      @JsonProperty("frame_threshold") int frameThreshold,
                                                                      @Schema(description = "Number of dBm without signal that may lie inside of a track. Signals that are further apart form separate tracks. Between 0 and 50.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                                      @JsonProperty("gap_threshold") int gapThreshold,
                                                                      @Schema(description = "Minutes a track must be recorded for to count, and minutes two tracks must be recorded at the same time for to raise an alert. Between 1 and 240.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                                      @JsonProperty("minimum_duration") int minimumDuration) {
        return new AutoValue_UpdateSignalTrackNetworkMonitorConfiguration(frameThreshold, gapThreshold, minimumDuration);
    }

}
