package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import java.util.List;
import org.joda.time.DateTime;

@AutoValue
public abstract class AssetRecognitionsResponse {

    @JsonProperty("available")
    public abstract boolean available();

    @JsonProperty("recognitions")
    public abstract List<AssetRecognitionResponse> recognitions();

    @JsonProperty("ended")
    public abstract List<AssetRecognitionResponse> ended();

    @Nullable
    @JsonProperty("evaluated_at")
    public abstract DateTime evaluatedAt();

    @JsonProperty("evaluation_pending")
    public abstract boolean evaluationPending();

    @JsonProperty("forwards_traffic")
    public abstract boolean forwardsTraffic();

    @JsonProperty("max_ended")
    public abstract int maxEnded();

    public static AssetRecognitionsResponse create(boolean available, List<AssetRecognitionResponse> recognitions, List<AssetRecognitionResponse> ended, DateTime evaluatedAt, boolean evaluationPending, boolean forwardsTraffic, int maxEnded) {
        return builder()
                .available(available)
                .recognitions(recognitions)
                .ended(ended)
                .evaluatedAt(evaluatedAt)
                .evaluationPending(evaluationPending)
                .forwardsTraffic(forwardsTraffic)
                .maxEnded(maxEnded)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AssetRecognitionsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder forwardsTraffic(boolean forwardsTraffic);
        public abstract Builder maxEnded(int maxEnded);
        public abstract Builder available(boolean available);
        public abstract Builder recognitions(List<AssetRecognitionResponse> recognitions);
        public abstract Builder ended(List<AssetRecognitionResponse> ended);
        public abstract Builder evaluatedAt(DateTime evaluatedAt);
        public abstract Builder evaluationPending(boolean evaluationPending);
        public abstract AssetRecognitionsResponse build();
    }

}
