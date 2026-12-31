package app.nzyme.core.rest.responses.dot11.devices;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.UUID;

@AutoValue
public abstract class Dot11DeviceExclusionReferenceResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("name")
    public abstract String name();

    @JsonProperty("enabled")
    public abstract boolean enabled();

    public static Dot11DeviceExclusionReferenceResponse create(UUID uuid,
                                                               String name,
                                                               boolean enabled) {
        return builder()
                .uuid(uuid)
                .name(name)
                .enabled(enabled)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11DeviceExclusionReferenceResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder name(String name);

        public abstract Builder enabled(boolean enabled);

        public abstract Dot11DeviceExclusionReferenceResponse build();
    }

}
