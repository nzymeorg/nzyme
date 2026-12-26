package app.nzyme.core.rest.responses.dot11.bandits;

import app.nzyme.plugin.rest.configuration.ConfigurationEntryResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class BanditsConfigurationResponse {

    @JsonProperty("detection")
    public abstract List<ConfigurationEntryResponse> detection();

    @JsonProperty("alerts")
    public abstract List<ConfigurationEntryResponse> alerts();

    public static BanditsConfigurationResponse create(List<ConfigurationEntryResponse> detection,
                                                      List<ConfigurationEntryResponse> alerts) {
        return builder()
                .detection(detection)
                .alerts(alerts)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditsConfigurationResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder detection(List<ConfigurationEntryResponse> detection);

        public abstract Builder alerts(List<ConfigurationEntryResponse> alerts);

        public abstract BanditsConfigurationResponse build();
    }

}
