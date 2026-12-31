package app.nzyme.core.rest.responses.context;

import app.nzyme.core.rest.responses.dot11.devices.Dot11RecognizedDeviceSummaryResponse;
import app.nzyme.core.rest.responses.ethernet.assets.recognition.AssetRecognitionReferenceResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

import javax.annotation.Nullable;
import java.util.List;

@AutoValue
public abstract class EnrichedMacAddressContextDetailsResponse {

    @JsonProperty("context")
    @Nullable
    public abstract MacAddressContextDetailsResponse context();

    @JsonProperty("context_type")
    public abstract MacAddressContextTypeResponse contextType();

    @JsonProperty("serves_dot11_monitored_network")
    @Nullable
    public abstract Dot11MonitoredNetworkContextResponse servesDot11MonitoredNetwork();

    @Schema(description = "Tags of the asset that has this MAC address, ordered by name. Empty if there is no "
            + "such asset or it has no tags.")
    @JsonProperty("tags")
    public abstract List<MacAddressTagResponse> tags();

    @Schema(description = "Devices that the asset that has this MAC address is currently recognized as by the "
            + "Ethernet device definitions. Empty if there is no such asset or it is recognized as nothing.")
    @JsonProperty("asset_recognitions")
    public abstract List<AssetRecognitionReferenceResponse> assetRecognitions();

    @Schema(description = "Devices that taps the calling user can access recognized this MAC address as when it "
            + "acted as a BSSID, by the WiFi device definitions, ordered by name. Up to 100. Empty if it was "
            + "recognized as nothing.")
    @JsonProperty("dot11_recognized_devices")
    public abstract List<Dot11RecognizedDeviceSummaryResponse> dot11RecognizedDevices();

    public static EnrichedMacAddressContextDetailsResponse create(MacAddressContextDetailsResponse context, MacAddressContextTypeResponse contextType, Dot11MonitoredNetworkContextResponse servesDot11MonitoredNetwork, List<MacAddressTagResponse> tags, List<AssetRecognitionReferenceResponse> assetRecognitions, List<Dot11RecognizedDeviceSummaryResponse> dot11RecognizedDevices) {
        return builder()
                .context(context)
                .contextType(contextType)
                .servesDot11MonitoredNetwork(servesDot11MonitoredNetwork)
                .tags(tags)
                .assetRecognitions(assetRecognitions)
                .dot11RecognizedDevices(dot11RecognizedDevices)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_EnrichedMacAddressContextDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder context(MacAddressContextDetailsResponse context);

        public abstract Builder contextType(MacAddressContextTypeResponse contextType);

        public abstract Builder servesDot11MonitoredNetwork(Dot11MonitoredNetworkContextResponse servesDot11MonitoredNetwork);

        public abstract Builder tags(List<MacAddressTagResponse> tags);

        public abstract Builder assetRecognitions(List<AssetRecognitionReferenceResponse> assetRecognitions);

        public abstract Builder dot11RecognizedDevices(List<Dot11RecognizedDeviceSummaryResponse> dot11RecognizedDevices);

        public abstract EnrichedMacAddressContextDetailsResponse build();
    }
}
