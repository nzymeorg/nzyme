package app.nzyme.core.rest.responses.dot11.advertisements;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

@AutoValue
public abstract class AdvertisementAnomaliesDeletedResponse {

    @JsonProperty("deleted")
    public abstract int deleted();

    public static AdvertisementAnomaliesDeletedResponse create(int deleted) {
        return builder()
                .deleted(deleted)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementAnomaliesDeletedResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder deleted(int deleted);

        public abstract AdvertisementAnomaliesDeletedResponse build();
    }

}
