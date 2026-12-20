package app.nzyme.core.rest.responses.dot11.advertisements;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class AdvertisementAnomalyListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("types")
    public abstract List<AdvertisementAnomalyTypeCountResponse> types();

    @JsonProperty("anomalies")
    public abstract List<AdvertisementAnomalyDetailsResponse> anomalies();

    public static AdvertisementAnomalyListResponse create(long total, List<AdvertisementAnomalyTypeCountResponse> types, List<AdvertisementAnomalyDetailsResponse> anomalies) {
        return builder()
                .total(total)
                .types(types)
                .anomalies(anomalies)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementAnomalyListResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder total(long total);

        public abstract Builder types(List<AdvertisementAnomalyTypeCountResponse> types);

        public abstract Builder anomalies(List<AdvertisementAnomalyDetailsResponse> anomalies);

        public abstract AdvertisementAnomalyListResponse build();
    }

}
