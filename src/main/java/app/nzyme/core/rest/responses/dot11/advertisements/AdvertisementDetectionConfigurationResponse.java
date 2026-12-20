package app.nzyme.core.rest.responses.dot11.advertisements;

import app.nzyme.plugin.rest.configuration.ConfigurationEntryResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class AdvertisementDetectionConfigurationResponse {

    @JsonProperty("detections")
    public abstract List<ConfigurationEntryResponse> detections();

    @JsonProperty("alerts")
    public abstract List<ConfigurationEntryResponse> alerts();

    public static AdvertisementDetectionConfigurationResponse create(List<ConfigurationEntryResponse> detections, List<ConfigurationEntryResponse> alerts) {
        return builder()
                .detections(detections)
                .alerts(alerts)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementDetectionConfigurationResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder detections(List<ConfigurationEntryResponse> detections);

        public abstract Builder alerts(List<ConfigurationEntryResponse> alerts);

        public abstract AdvertisementDetectionConfigurationResponse build();
    }

}
