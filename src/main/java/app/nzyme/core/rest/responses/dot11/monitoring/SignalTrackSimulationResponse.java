package app.nzyme.core.rest.responses.dot11.monitoring;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@AutoValue
public abstract class SignalTrackSimulationResponse {

    @JsonProperty("sources")
    public abstract List<SignalTrackSimulationSourceResponse> sources();

    @Schema(description = "Number of combinations of BSSID, frequency and tap that recorded frames of the network.")
    @JsonProperty("total")
    public abstract long total();

    @Schema(description = "Maximum number of combinations that are simulated.")
    @JsonProperty("limit")
    public abstract int limit();

    @Schema(description = "Number of hours of recorded signal the simulation is based on.")
    @JsonProperty("hours")
    public abstract int hours();

    @Schema(description = "Maximum number of tracks the track detector follows per combination.")
    @JsonProperty("track_limit")
    public abstract int trackLimit();

    public static SignalTrackSimulationResponse create(List<SignalTrackSimulationSourceResponse> sources,
                                                       long total,
                                                       int limit,
                                                       int hours,
                                                       int trackLimit) {
        return new AutoValue_SignalTrackSimulationResponse(sources, total, limit, hours, trackLimit);
    }

}
