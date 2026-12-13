package app.nzyme.core.rest.responses.dot11.fingerprints;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@AutoValue
public abstract class BSSIDFingerprintsResponse {

    @Schema(description = "The fingerprint held by the most reports first.")
    @JsonProperty("fingerprints")
    public abstract List<BSSIDFingerprintResponse> fingerprints();

    @Schema(description = "True if the BSSID had more fingerprints in the time range than are returned.")
    @JsonProperty("limited")
    public abstract boolean limited();

    @Schema(description = "The most fingerprints that are returned.")
    @JsonProperty("limit")
    public abstract int limit();

    public static BSSIDFingerprintsResponse create(List<BSSIDFingerprintResponse> fingerprints, boolean limited, int limit) {
        return builder()
                .fingerprints(fingerprints)
                .limited(limited)
                .limit(limit)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BSSIDFingerprintsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder fingerprints(List<BSSIDFingerprintResponse> fingerprints);

        public abstract Builder limited(boolean limited);

        public abstract Builder limit(int limit);

        public abstract BSSIDFingerprintsResponse build();
    }

}
