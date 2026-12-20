package app.nzyme.core.rest.responses.dot11.advertisements;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class AdvertisementAnomalySsidListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("ssids")
    public abstract List<AdvertisementAnomalySsidDetailsResponse> ssids();

    public static AdvertisementAnomalySsidListResponse create(long total, List<AdvertisementAnomalySsidDetailsResponse> ssids) {
        return builder()
                .total(total)
                .ssids(ssids)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementAnomalySsidListResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder total(long total);

        public abstract Builder ssids(List<AdvertisementAnomalySsidDetailsResponse> ssids);

        public abstract AdvertisementAnomalySsidListResponse build();
    }

}
