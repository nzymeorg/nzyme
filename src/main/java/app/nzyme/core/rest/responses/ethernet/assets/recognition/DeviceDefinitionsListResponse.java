package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class DeviceDefinitionsListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("definitions")
    public abstract List<DeviceDefinitionResponse> definitions();

    public static DeviceDefinitionsListResponse create(long total, List<DeviceDefinitionResponse> definitions) {
        return builder()
                .total(total)
                .definitions(definitions)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceDefinitionsListResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder total(long total);
        public abstract Builder definitions(List<DeviceDefinitionResponse> definitions);
        public abstract DeviceDefinitionsListResponse build();
    }

}
