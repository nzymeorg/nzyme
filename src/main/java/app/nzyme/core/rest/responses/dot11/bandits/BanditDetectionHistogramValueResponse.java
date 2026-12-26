package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import org.joda.time.DateTime;

@AutoValue
public abstract class BanditDetectionHistogramValueResponse {

    @JsonProperty("bucket")
    public abstract DateTime bucket();

    @JsonProperty("detections")
    public abstract long detections();

    public static BanditDetectionHistogramValueResponse create(DateTime bucket, long detections) {
        return builder()
                .bucket(bucket)
                .detections(detections)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditDetectionHistogramValueResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder bucket(DateTime bucket);

        public abstract Builder detections(long detections);

        public abstract BanditDetectionHistogramValueResponse build();
    }

}
