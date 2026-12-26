package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.UUID;

@AutoValue
public abstract class CustomBanditCreatedResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    public static CustomBanditCreatedResponse create(UUID uuid) {
        return builder()
                .uuid(uuid)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_CustomBanditCreatedResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract CustomBanditCreatedResponse build();
    }

}
