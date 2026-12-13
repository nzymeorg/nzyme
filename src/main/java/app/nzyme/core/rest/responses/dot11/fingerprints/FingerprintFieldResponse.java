package app.nzyme.core.rest.responses.dot11.fingerprints;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

@AutoValue
public abstract class FingerprintFieldResponse {

    @JsonProperty("name")
    public abstract String name();

    @JsonProperty("value")
    public abstract String value();

    public static FingerprintFieldResponse create(String name, String value) {
        return builder()
                .name(name)
                .value(value)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FingerprintFieldResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder name(String name);

        public abstract Builder value(String value);

        public abstract FingerprintFieldResponse build();
    }

}
