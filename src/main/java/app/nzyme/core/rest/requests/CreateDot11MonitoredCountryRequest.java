package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;

@Schema(description = "Body for adding an expected country code to a monitored WiFi network.")
@AutoValue
public abstract class CreateDot11MonitoredCountryRequest {

    @NotEmpty
    public abstract String countryCode();

    @JsonCreator
    public static CreateDot11MonitoredCountryRequest create(@Schema(description = "Country code as the access points send it, two letters or digits like \"US\". NONE stands for frames without a country code, INVALID for frames whose country is not a code.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                            @JsonProperty("country_code") String countryCode) {
        return builder()
                .countryCode(countryCode)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_CreateDot11MonitoredCountryRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder countryCode(String countryCode);

        public abstract CreateDot11MonitoredCountryRequest build();
    }
}
