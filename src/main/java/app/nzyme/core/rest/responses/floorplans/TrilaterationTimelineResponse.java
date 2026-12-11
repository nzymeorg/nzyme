package app.nzyme.core.rest.responses.floorplans;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class TrilaterationTimelineResponse {

    @Schema(description = "Start of the time range. Null for a time range without a start.", nullable = true)
    @Nullable
    @JsonProperty("from")
    public abstract DateTime from();

    @Schema(description = "End of the time range. Null for a time range without an end.", nullable = true)
    @Nullable
    @JsonProperty("to")
    public abstract DateTime to();

    @Schema(description = "Length of a time bucket in milliseconds.")
    @JsonProperty("bucket_size_ms")
    public abstract long bucketSizeMs();

    @Schema(description = "The time buckets in which a tap recorded the source, in the order of time. Buckets "
            + "without a recording are left out.")
    @JsonProperty("buckets")
    public abstract List<TrilaterationTimelineBucketResponse> buckets();

    public static TrilaterationTimelineResponse create(@Nullable DateTime from, @Nullable DateTime to, long bucketSizeMs,
                                                       List<TrilaterationTimelineBucketResponse> buckets) {
        return new AutoValue_TrilaterationTimelineResponse(from, to, bucketSizeMs, buckets);
    }

    @AutoValue
    public abstract static class TrilaterationTimelineBucketResponse {

        @JsonProperty("bucket")
        public abstract DateTime bucket();

        @Schema(description = "What the taps recorded in the bucket, as pairs of the index of the tap in the taps of "
                + "the response and the average signal strength in dBm. A tap that was moved is listed there once for "
                + "every position, so the index also tells where the tap was. A position of the bucket is in the "
                + "positions of the response under the same time.", example = "[[0, -61.5], [2, -78.0]]")
        @JsonProperty("readings")
        public abstract List<List<Number>> readings();

        public static TrilaterationTimelineBucketResponse create(DateTime bucket, List<List<Number>> readings) {
            return new AutoValue_TrilaterationTimelineResponse_TrilaterationTimelineBucketResponse(bucket, readings);
        }

    }

}
