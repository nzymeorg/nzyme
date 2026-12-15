package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import java.util.List;

@AutoValue
public abstract class DeviceIndicatorResponse {

    @JsonProperty("id")
    public abstract String id();

    @JsonProperty("observable")
    public abstract String observable();

    @JsonProperty("observable_title")
    public abstract String observableTitle();

    @JsonProperty("match")
    public abstract String match();

    @JsonProperty("values")
    public abstract List<String> values();

    @JsonProperty("weight")
    public abstract int weight();

    @JsonProperty("required")
    public abstract boolean required();

    @Nullable
    @JsonProperty("description")
    public abstract String description();

    public static DeviceIndicatorResponse create(String id, String observable, String observableTitle, String match, List<String> values, int weight, boolean required, String description) {
        return builder()
                .id(id)
                .observable(observable)
                .observableTitle(observableTitle)
                .match(match)
                .values(values)
                .weight(weight)
                .required(required)
                .description(description)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceIndicatorResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(String id);
        public abstract Builder observable(String observable);
        public abstract Builder observableTitle(String observableTitle);
        public abstract Builder match(String match);
        public abstract Builder values(List<String> values);
        public abstract Builder weight(int weight);
        public abstract Builder required(boolean required);
        public abstract Builder description(String description);
        public abstract DeviceIndicatorResponse build();
    }

}
