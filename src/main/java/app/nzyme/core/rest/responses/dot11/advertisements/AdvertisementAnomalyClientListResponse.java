package app.nzyme.core.rest.responses.dot11.advertisements;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class AdvertisementAnomalyClientListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("clients")
    public abstract List<AdvertisementAnomalyClientDetailsResponse> clients();

    public static AdvertisementAnomalyClientListResponse create(long total, List<AdvertisementAnomalyClientDetailsResponse> clients) {
        return builder()
                .total(total)
                .clients(clients)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementAnomalyClientListResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder total(long total);

        public abstract Builder clients(List<AdvertisementAnomalyClientDetailsResponse> clients);

        public abstract AdvertisementAnomalyClientListResponse build();
    }

}
