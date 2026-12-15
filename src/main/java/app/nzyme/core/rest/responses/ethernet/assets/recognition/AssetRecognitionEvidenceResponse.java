package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

@AutoValue
public abstract class AssetRecognitionEvidenceResponse {

    @JsonProperty("indicator")
    public abstract String indicator();

    @JsonProperty("observable")
    public abstract String observable();

    @JsonProperty("observable_title")
    public abstract String observableTitle();

    @JsonProperty("value")
    public abstract String value();

    @JsonProperty("weight")
    public abstract int weight();

    @Nullable
    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    @Nullable
    @JsonProperty("description")
    public abstract String description();

    public static AssetRecognitionEvidenceResponse create(String indicator, String observable, String observableTitle, String value, int weight, DateTime lastSeen, String description) {
        return builder()
                .indicator(indicator)
                .observable(observable)
                .observableTitle(observableTitle)
                .value(value)
                .weight(weight)
                .lastSeen(lastSeen)
                .description(description)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AssetRecognitionEvidenceResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder indicator(String indicator);
        public abstract Builder observable(String observable);
        public abstract Builder observableTitle(String observableTitle);
        public abstract Builder value(String value);
        public abstract Builder weight(int weight);
        public abstract Builder lastSeen(DateTime lastSeen);
        public abstract Builder description(String description);
        public abstract AssetRecognitionEvidenceResponse build();
    }

}
