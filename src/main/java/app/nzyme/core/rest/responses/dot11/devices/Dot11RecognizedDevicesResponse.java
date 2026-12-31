package app.nzyme.core.rest.responses.dot11.devices;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@AutoValue
public abstract class Dot11RecognizedDevicesResponse {

    @Schema(description = "If this node holds WiFi device definitions of Nzyme Connect.")
    @JsonProperty("loaded")
    public abstract boolean loaded();

    @JsonProperty("devices")
    public abstract List<Dot11RecognizedDeviceResponse> devices();

    @Schema(description = "The most devices that are returned.")
    @JsonProperty("limit")
    public abstract int limit();

    @Schema(description = "If the BSSID was recognized as more devices than were returned.")
    @JsonProperty("limited")
    public abstract boolean limited();

    public static Dot11RecognizedDevicesResponse create(boolean loaded,
                                                        List<Dot11RecognizedDeviceResponse> devices,
                                                        int limit,
                                                        boolean limited) {
        return builder()
                .loaded(loaded)
                .devices(devices)
                .limit(limit)
                .limited(limited)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11RecognizedDevicesResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder loaded(boolean loaded);

        public abstract Builder devices(List<Dot11RecognizedDeviceResponse> devices);

        public abstract Builder limit(int limit);

        public abstract Builder limited(boolean limited);

        public abstract Dot11RecognizedDevicesResponse build();
    }

}
