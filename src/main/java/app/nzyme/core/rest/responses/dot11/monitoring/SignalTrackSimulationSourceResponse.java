package app.nzyme.core.rest.responses.dot11.monitoring;

import app.nzyme.core.dot11.tracks.TrackDetection;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

@AutoValue
public abstract class SignalTrackSimulationSourceResponse {

    @JsonProperty("bssid")
    public abstract String bssid();

    @Schema(description = "Frequency in MHz.")
    @JsonProperty("frequency")
    public abstract int frequency();

    @JsonProperty("tap_uuid")
    public abstract UUID tapUuid();

    @JsonProperty("tap_name")
    public abstract String tapName();

    @Schema(description = "Number of frames the tap recorded of the BSSID on the frequency.")
    @JsonProperty("frames")
    public abstract long frames();

    @Schema(description = "Number of tracks with the configuration of the monitored network.")
    @JsonProperty("current_tracks")
    public abstract int currentTracks();

    @Schema(description = "Number of those tracks that were recorded at the same time as another one. Any raises "
            + "an alert.")
    @JsonProperty("current_simultaneous_tracks")
    public abstract int currentSimultaneousTracks();

    @Schema(description = "If the track detector reached its maximum number of tracks with the configuration of "
            + "the monitored network.")
    @JsonProperty("current_limited")
    public abstract boolean currentLimited();

    @Schema(description = "If the signal track monitor raises an alert with the configuration of the monitored "
            + "network: tracks were recorded at the same time or the maximum number of tracks was reached.")
    @JsonProperty("current_alert")
    public abstract boolean currentAlert();

    @Schema(description = "Number of tracks with the simulated configuration.")
    @JsonProperty("simulated_tracks")
    public abstract int simulatedTracks();

    @Schema(description = "Number of those tracks that were recorded at the same time as another one. Any would "
            + "raise an alert.")
    @JsonProperty("simulated_simultaneous_tracks")
    public abstract int simulatedSimultaneousTracks();

    @Schema(description = "If the track detector reached its maximum number of tracks with the simulated configuration.")
    @JsonProperty("simulated_limited")
    public abstract boolean simulatedLimited();

    @Schema(description = "If the signal track monitor would raise an alert with the simulated configuration.")
    @JsonProperty("simulated_alert")
    public abstract boolean simulatedAlert();

    public static SignalTrackSimulationSourceResponse create(String bssid,
                                                             int frequency,
                                                             UUID tapUuid,
                                                             String tapName,
                                                             long frames,
                                                             TrackDetection current,
                                                             TrackDetection simulated) {
        return new AutoValue_SignalTrackSimulationSourceResponse(
                bssid, frequency, tapUuid, tapName, frames,
                current.tracks().size(), current.simultaneousTrackCount(), current.limited(), current.raisesAlert(),
                simulated.tracks().size(), simulated.simultaneousTrackCount(), simulated.limited(),
                simulated.raisesAlert()
        );
    }

}
