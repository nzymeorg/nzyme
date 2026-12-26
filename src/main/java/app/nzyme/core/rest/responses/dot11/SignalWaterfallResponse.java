package app.nzyme.core.rest.responses.dot11;

import app.nzyme.core.dot11.tracks.TrackDetection;
import app.nzyme.core.dot11.tracks.TrackDetector;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;
import java.util.stream.IntStream;

@AutoValue
public abstract class SignalWaterfallResponse {

    @JsonProperty("z")
    public abstract List<List<Long>> z();

    @JsonProperty("x")
    public abstract List<Integer> x();

    @JsonProperty("y")
    public abstract List<DateTime> y();

    @JsonProperty("tracks")
    @Nullable
    public abstract List<SignalWaterfallTrackResponse> tracks();

    @Schema(description = "If at least two tracks were recorded at the same time. This is what the signal track "
            + "alert of a monitored network is raised for.")
    @JsonProperty("simultaneous_tracks")
    @Nullable
    public abstract Boolean simultaneousTracks();

    @Schema(description = "If tracks were recorded at the same time with the frames of one transmitter split between "
            + "them. Such tracks are not counted as tracks at the same time and raise no alert.")
    @JsonProperty("split_signal")
    @Nullable
    public abstract Boolean splitSignal();

    @Schema(description = "Number of minutes the track detector combined into one step to have enough frames.")
    @JsonProperty("detector_window_minutes")
    @Nullable
    public abstract Integer detectorWindowMinutes();

    @Schema(description = "If the track detector reached its maximum number of tracks and left signal out. The "
            + "signal track alert of a monitored network is raised for this as well.")
    @JsonProperty("tracks_limited")
    @Nullable
    public abstract Boolean tracksLimited();

    @Schema(description = "Maximum number of tracks the track detector follows.")
    @JsonProperty("track_limit")
    @Nullable
    public abstract Integer trackLimit();

    @JsonProperty("detector_configuration")
    @Nullable
    public abstract SignalWaterfallConfigurationResponse detectorConfiguration();

    public static SignalWaterfallResponse create(List<List<Long>> z, List<Integer> x, List<DateTime> y, List<SignalWaterfallTrackResponse> tracks, Boolean simultaneousTracks, Boolean splitSignal, Integer detectorWindowMinutes, Boolean tracksLimited, Integer trackLimit, SignalWaterfallConfigurationResponse detectorConfiguration) {
        return builder()
                .z(z)
                .x(x)
                .y(y)
                .tracks(tracks)
                .simultaneousTracks(simultaneousTracks)
                .splitSignal(splitSignal)
                .detectorWindowMinutes(detectorWindowMinutes)
                .tracksLimited(tracksLimited)
                .trackLimit(trackLimit)
                .detectorConfiguration(detectorConfiguration)
                .build();
    }

    public static SignalWaterfallResponse create(TrackDetector.TrackDetectorHeatmapData heatmap,
                                                 TrackDetection detection,
                                                 SignalWaterfallConfigurationResponse detectorConfiguration) {
        return create(
                heatmap.z(),
                IntStream.range(TrackDetector.SIGNAL_MINIMUM, 0).boxed().toList(),
                heatmap.y(),
                detection.tracks().stream()
                        .map(track -> SignalWaterfallTrackResponse.create(
                                track.start(), track.end(), track.centerline(), track.minSignal(), track.maxSignal(),
                                track.simultaneous(),
                                track.periods().stream()
                                        .map(period -> SignalWaterfallTrackPeriodResponse.create(period.start(), period.end()))
                                        .toList()
                        ))
                        .toList(),
                detection.simultaneousTracks(),
                detection.splitSignal(),
                detection.windowMinutes(),
                detection.limited(),
                TrackDetector.MAXIMUM_TRACKS,
                detectorConfiguration
        );
    }

    public static Builder builder() {
        return new AutoValue_SignalWaterfallResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder z(List<List<Long>> z);

        public abstract Builder x(List<Integer> x);

        public abstract Builder y(List<DateTime> y);

        public abstract Builder tracks(List<SignalWaterfallTrackResponse> tracks);

        public abstract Builder simultaneousTracks(Boolean simultaneousTracks);

        public abstract Builder splitSignal(Boolean splitSignal);

        public abstract Builder detectorWindowMinutes(Integer detectorWindowMinutes);

        public abstract Builder tracksLimited(Boolean tracksLimited);

        public abstract Builder trackLimit(Integer trackLimit);

        public abstract Builder detectorConfiguration(SignalWaterfallConfigurationResponse detectorConfiguration);

        public abstract SignalWaterfallResponse build();
    }
}
