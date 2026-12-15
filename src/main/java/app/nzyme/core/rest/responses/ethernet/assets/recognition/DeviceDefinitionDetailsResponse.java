package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class DeviceDefinitionDetailsResponse {

    @JsonProperty("definition")
    public abstract DeviceDefinitionResponse definition();

    @JsonProperty("threshold")
    public abstract int threshold();

    @JsonProperty("evidence_window_days")
    public abstract int evidenceWindowDays();

    @JsonProperty("indicators_readable")
    public abstract boolean indicatorsReadable();

    @JsonProperty("indicators")
    public abstract List<DeviceIndicatorResponse> indicators();

    @JsonProperty("ancestors")
    public abstract List<DeviceReferenceResponse> ancestors();

    @JsonProperty("children")
    public abstract List<DeviceReferenceResponse> children();

    public static DeviceDefinitionDetailsResponse create(DeviceDefinitionResponse definition, int threshold, int evidenceWindowDays, boolean indicatorsReadable, List<DeviceIndicatorResponse> indicators, List<DeviceReferenceResponse> ancestors, List<DeviceReferenceResponse> children) {
        return builder()
                .definition(definition)
                .threshold(threshold)
                .evidenceWindowDays(evidenceWindowDays)
                .indicatorsReadable(indicatorsReadable)
                .indicators(indicators)
                .ancestors(ancestors)
                .children(children)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceDefinitionDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder definition(DeviceDefinitionResponse definition);
        public abstract Builder threshold(int threshold);
        public abstract Builder evidenceWindowDays(int evidenceWindowDays);
        public abstract Builder indicatorsReadable(boolean indicatorsReadable);
        public abstract Builder indicators(List<DeviceIndicatorResponse> indicators);
        public abstract Builder ancestors(List<DeviceReferenceResponse> ancestors);
        public abstract Builder children(List<DeviceReferenceResponse> children);
        public abstract DeviceDefinitionDetailsResponse build();
    }

}
