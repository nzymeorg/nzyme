package app.nzyme.core.rest.responses.dot11.advertisements;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class AdvertisementExclusionsListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("exclusions")
    public abstract List<AdvertisementExclusionResponse> exclusions();

    public static AdvertisementExclusionsListResponse create(long total, List<AdvertisementExclusionResponse> exclusions) {
        return builder()
                .total(total)
                .exclusions(exclusions)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementExclusionsListResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder total(long total);

        public abstract Builder exclusions(List<AdvertisementExclusionResponse> exclusions);

        public abstract AdvertisementExclusionsListResponse build();
    }

}
