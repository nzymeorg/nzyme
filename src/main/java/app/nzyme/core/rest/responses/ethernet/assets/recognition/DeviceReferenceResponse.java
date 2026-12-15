package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

@AutoValue
public abstract class DeviceReferenceResponse {

    @JsonProperty("id")
    public abstract String id();

    @Nullable
    @JsonProperty("name")
    public abstract String name();

    public static DeviceReferenceResponse create(String id, String name) {
        return builder()
                .id(id)
                .name(name)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceReferenceResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(String id);
        public abstract Builder name(String name);
        public abstract DeviceReferenceResponse build();
    }

}
