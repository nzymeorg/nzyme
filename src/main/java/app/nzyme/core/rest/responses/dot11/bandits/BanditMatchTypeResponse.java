package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

@AutoValue
public abstract class BanditMatchTypeResponse {

    @JsonProperty("key")
    public abstract String key();

    @JsonProperty("title")
    public abstract String title();

    public static BanditMatchTypeResponse create(String key, String title) {
        return builder()
                .key(key)
                .title(title)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditMatchTypeResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder key(String key);

        public abstract Builder title(String title);

        public abstract BanditMatchTypeResponse build();
    }

}
