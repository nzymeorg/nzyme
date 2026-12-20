package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import jakarta.validation.constraints.NotNull;

import java.util.List;

@Schema(description = "Body for importing BSSIDs, channels, security suites and country codes into a monitored WiFi network.")
@AutoValue
public abstract class ImportMonitoredNetworkDataRequest {

    @NotNull
    public abstract List<ImportMonitoredNetworkDataBSSIDRequest> bssids();

    @NotNull
    public abstract List<Long> channels();

    @NotNull
    public abstract List<String> securitySuites();

    @Nullable
    public abstract List<String> countryCodes();

    @JsonCreator
    public static ImportMonitoredNetworkDataRequest create(@Schema(description = "Expected BSSIDs of the network and their fingerprints.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                           @JsonProperty("bssids") List<ImportMonitoredNetworkDataBSSIDRequest> bssids,
                                                           @Schema(description = "Expected channel frequencies in MHz.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                           @JsonProperty("channels") List<Long> channels,
                                                           @Schema(description = "Expected security suite identifiers like \"WPA2-PSK-CCMP/CCMP\".", requiredMode = Schema.RequiredMode.REQUIRED)
                                                           @JsonProperty("security_suites") List<String> securitySuites,
                                                           @Schema(description = "Expected country codes as the access points send them, like \"US\". NONE stands for frames without a country code, INVALID for frames whose country is not a code.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                           @JsonProperty("country_codes") List<String> countryCodes) {
        return builder()
                .bssids(bssids)
                .channels(channels)
                .securitySuites(securitySuites)
                .countryCodes(countryCodes)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_ImportMonitoredNetworkDataRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder bssids(@NotNull List<ImportMonitoredNetworkDataBSSIDRequest> bssids);

        public abstract Builder channels(@NotNull List<Long> channels);

        public abstract Builder securitySuites(@NotNull List<String> securitySuites);

        public abstract Builder countryCodes(@Nullable List<String> countryCodes);

        public abstract ImportMonitoredNetworkDataRequest build();
    }

}
