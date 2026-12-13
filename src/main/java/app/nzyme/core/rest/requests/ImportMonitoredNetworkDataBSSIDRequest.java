package app.nzyme.core.rest.requests;

import app.nzyme.core.rest.constraints.MacAddress;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Map;

@Schema(description = "A BSSID and its fingerprints inside a monitored WiFi network data import.")
@AutoValue
public abstract class ImportMonitoredNetworkDataBSSIDRequest {

    @MacAddress
    public abstract String bssid();

    @NotNull
    public abstract List<String> fingerprints();

    @Nullable
    public abstract Map<String, Integer> frameTypes();

    @JsonCreator
    public static ImportMonitoredNetworkDataBSSIDRequest create(@Schema(description = "BSSID MAC address like \"00:11:22:33:44:55\".", requiredMode = Schema.RequiredMode.REQUIRED)
                                                                @JsonProperty("bssid") String bssid,
                                                                @Schema(description = "Expected WiFi fingerprints of this BSSID, at the high resolution.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                                @JsonProperty("fingerprints") List<String> fingerprints,
                                                                @Schema(description = "The frames each fingerprint is expected in, by fingerprint: 1 for beacons, 2 for probe responses, 3 for both. A fingerprint that is not listed is expected in both.")
                                                                @JsonProperty("frame_types") @Nullable Map<String, Integer> frameTypes) {
        return builder()
                .bssid(bssid)
                .fingerprints(fingerprints)
                .frameTypes(frameTypes)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_ImportMonitoredNetworkDataBSSIDRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder bssid(String bssid);

        public abstract Builder fingerprints(@NotNull List<String> fingerprints);

        public abstract Builder frameTypes(@Nullable Map<String, Integer> frameTypes);

        public abstract ImportMonitoredNetworkDataBSSIDRequest build();
    }
}
