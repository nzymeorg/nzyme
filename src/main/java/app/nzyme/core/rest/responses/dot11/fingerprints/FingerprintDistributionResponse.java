package app.nzyme.core.rest.responses.dot11.fingerprints;

import app.nzyme.core.rest.responses.shared.ThreeColumnTableHistogramResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

@AutoValue
public abstract class FingerprintDistributionResponse {

    @Schema(description = "The resolution the fingerprints were counted at: HIGH, MEDIUM or LOW.")
    @JsonProperty("resolution")
    public abstract String resolution();

    @Schema(description = "Number of access points that match the filters.")
    @JsonProperty("access_points")
    public abstract long accessPoints();

    @Schema(description = "Number of matching access points that have a fingerprint at the resolution. The others "
            + "are not counted: they were recorded without a fingerprint or, at a lower resolution, without "
            + "the parameters of their fingerprints.")
    @JsonProperty("counted_access_points")
    public abstract long countedAccessPoints();

    @Schema(description = "Number of distinct fingerprints of the counted access points.")
    @JsonProperty("fingerprints")
    public abstract long fingerprints();

    @Schema(description = "Number of fingerprints that only one of the counted access points has.")
    @JsonProperty("fingerprints_of_one_access_point")
    public abstract long fingerprintsOfOneAccessPoint();

    @Schema(description = "Number of counted access points that have more than one fingerprint.")
    @JsonProperty("access_points_with_several_fingerprints")
    public abstract long accessPointsWithSeveralFingerprints();

    @Schema(description = "One row per fingerprint: the fingerprint, the number of access points that have it and "
            + "the number of distinct SSIDs those access points advertise. The total is the number of "
            + "distinct fingerprints.")
    @JsonProperty("histogram")
    public abstract ThreeColumnTableHistogramResponse histogram();

    public static FingerprintDistributionResponse create(String resolution, long accessPoints, long countedAccessPoints, long fingerprints, long fingerprintsOfOneAccessPoint, long accessPointsWithSeveralFingerprints, ThreeColumnTableHistogramResponse histogram) {
        return builder()
                .resolution(resolution)
                .accessPoints(accessPoints)
                .countedAccessPoints(countedAccessPoints)
                .fingerprints(fingerprints)
                .fingerprintsOfOneAccessPoint(fingerprintsOfOneAccessPoint)
                .accessPointsWithSeveralFingerprints(accessPointsWithSeveralFingerprints)
                .histogram(histogram)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FingerprintDistributionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder resolution(String resolution);

        public abstract Builder accessPoints(long accessPoints);

        public abstract Builder countedAccessPoints(long countedAccessPoints);

        public abstract Builder fingerprints(long fingerprints);

        public abstract Builder fingerprintsOfOneAccessPoint(long fingerprintsOfOneAccessPoint);

        public abstract Builder accessPointsWithSeveralFingerprints(long accessPointsWithSeveralFingerprints);

        public abstract Builder histogram(ThreeColumnTableHistogramResponse histogram);

        public abstract FingerprintDistributionResponse build();
    }

}
