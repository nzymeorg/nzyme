package app.nzyme.core.rest.responses.dot11.monitoring;

import app.nzyme.plugin.rest.configuration.ConfigurationEntryResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

@AutoValue
public abstract class BanditsConfigurationResponse {

    @JsonProperty("alert_on_built_in")
    public abstract ConfigurationEntryResponse alertOnBuiltIn();

    public static BanditsConfigurationResponse create(ConfigurationEntryResponse alertOnBuiltIn) {
        return builder()
                .alertOnBuiltIn(alertOnBuiltIn)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditsConfigurationResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder alertOnBuiltIn(ConfigurationEntryResponse alertOnBuiltIn);

        public abstract BanditsConfigurationResponse build();
    }

}
