package app.nzyme.core.rest.responses.dot11.advertisements;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

@AutoValue
public abstract class AdvertisementAnomalyTypeCountResponse {

    @JsonProperty("type")
    public abstract String type();

    @JsonProperty("title")
    public abstract String title();

    @JsonProperty("anomalies")
    public abstract long anomalies();

    public static AdvertisementAnomalyTypeCountResponse create(String type, String title, long anomalies) {
        return builder()
                .type(type)
                .title(title)
                .anomalies(anomalies)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementAnomalyTypeCountResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder type(String type);

        public abstract Builder title(String title);

        public abstract Builder anomalies(long anomalies);

        public abstract AdvertisementAnomalyTypeCountResponse build();
    }

}
