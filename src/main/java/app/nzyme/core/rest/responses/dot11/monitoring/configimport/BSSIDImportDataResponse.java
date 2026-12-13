package app.nzyme.core.rest.responses.dot11.monitoring.configimport;

import app.nzyme.core.rest.responses.dot11.Dot11MacAddressResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@AutoValue
public abstract class BSSIDImportDataResponse {

    @JsonProperty("bssid")
    public abstract Dot11MacAddressResponse bssid();

    @JsonProperty("fingerprints")
    public abstract List<FingerprintImportDataResponse> fingerprints();

    @JsonProperty("exists")
    public abstract boolean exists();

    @Schema(description = "True if the BSSID had more fingerprints in the last 24 hours than are returned.")
    @JsonProperty("fingerprints_limited")
    public abstract boolean fingerprintsLimited();

    @Schema(description = "The most fingerprints that are returned for a BSSID.")
    @JsonProperty("fingerprints_limit")
    public abstract int fingerprintsLimit();

    @Schema(description = "True if the fingerprints of the BSSID could not be read in time. None are returned then.")
    @JsonProperty("fingerprints_unavailable")
    public abstract boolean fingerprintsUnavailable();

    public static BSSIDImportDataResponse create(Dot11MacAddressResponse bssid, List<FingerprintImportDataResponse> fingerprints, boolean exists, boolean fingerprintsLimited, int fingerprintsLimit, boolean fingerprintsUnavailable) {
        return builder()
                .bssid(bssid)
                .fingerprints(fingerprints)
                .exists(exists)
                .fingerprintsLimited(fingerprintsLimited)
                .fingerprintsLimit(fingerprintsLimit)
                .fingerprintsUnavailable(fingerprintsUnavailable)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BSSIDImportDataResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder bssid(Dot11MacAddressResponse bssid);

        public abstract Builder fingerprints(List<FingerprintImportDataResponse> fingerprints);

        public abstract Builder exists(boolean exists);

        public abstract Builder fingerprintsLimited(boolean fingerprintsLimited);

        public abstract Builder fingerprintsLimit(int fingerprintsLimit);

        public abstract Builder fingerprintsUnavailable(boolean fingerprintsUnavailable);

        public abstract BSSIDImportDataResponse build();
    }
}
