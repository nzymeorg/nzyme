package app.nzyme.core.rest.responses.dot11;

import app.nzyme.core.dot11.tracks.db.TrackDetectorConfig;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.UUID;

@AutoValue
public abstract class SignalWaterfallConfigurationResponse {

    @Schema(description = "Share of the frames of the most frequent signal strength that a signal strength needs "
            + "to be part of a track, in percent.")
    @JsonProperty("frame_threshold")
    public abstract int frameThreshold();

    @Schema(description = "Number of dBm without signal that may lie inside of a track. Signals that are further "
            + "apart form separate tracks.")
    @JsonProperty("gap_threshold")
    public abstract int gapThreshold();

    @Schema(description = "Minutes a track must be recorded for to count, and minutes two tracks must be recorded "
            + "at the same time for to raise an alert.")
    @JsonProperty("minimum_duration")
    public abstract int minimumDuration();

    @Schema(description = "UUID of the monitored network the BSSID is an expected BSSID of and that the configuration "
            + "is taken from. Only returned to users who can manage WiFi monitoring.")
    @JsonProperty("monitored_network_uuid")
    @Nullable
    public abstract UUID monitoredNetworkUuid();

    @Schema(description = "All monitored networks the BSSID is an expected BSSID of, oldest first. The "
            + "configuration is the one of the first unless another one is selected. Only returned to users who can "
            + "manage WiFi monitoring.")
    @JsonProperty("monitored_networks")
    @Nullable
    public abstract List<SignalWaterfallMonitoredNetworkResponse> monitoredNetworks();

    public static SignalWaterfallConfigurationResponse create(TrackDetectorConfig config,
                                                              @Nullable UUID monitoredNetworkUuid,
                                                              @Nullable List<SignalWaterfallMonitoredNetworkResponse> monitoredNetworks) {
        return new AutoValue_SignalWaterfallConfigurationResponse(
                config.frameThreshold(), config.gapThreshold(), config.minimumDuration(), monitoredNetworkUuid,
                monitoredNetworks
        );
    }

}
