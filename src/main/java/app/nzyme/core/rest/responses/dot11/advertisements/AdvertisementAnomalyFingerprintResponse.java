package app.nzyme.core.rest.responses.dot11.advertisements;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

@AutoValue
public abstract class AdvertisementAnomalyFingerprintResponse {

    @JsonProperty("fingerprint")
    public abstract String fingerprint();

    @JsonProperty("networks")
    public abstract long networks();

    @JsonProperty("bssids")
    public abstract long bssids();

    @Nullable
    @JsonProperty("exclusion")
    public abstract AdvertisementExclusionReferenceResponse exclusion();

    public static AdvertisementAnomalyFingerprintResponse create(String fingerprint, long networks, long bssids, @Nullable AdvertisementExclusionReferenceResponse exclusion) {
        return builder()
                .fingerprint(fingerprint)
                .networks(networks)
                .bssids(bssids)
                .exclusion(exclusion)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementAnomalyFingerprintResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder fingerprint(String fingerprint);

        public abstract Builder networks(long networks);

        public abstract Builder bssids(long bssids);

        public abstract Builder exclusion(@Nullable AdvertisementExclusionReferenceResponse exclusion);

        public abstract AdvertisementAnomalyFingerprintResponse build();
    }

}
