package app.nzyme.core.rest.responses.dot11.fingerprints;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "One of the parameters that fingerprints are built from.")
@AutoValue
public abstract class FingerprintParameterReferenceResponse {

    @JsonProperty("parameter")
    public abstract String parameter();

    @JsonProperty("title")
    public abstract String title();

    public static FingerprintParameterReferenceResponse create(String parameter, String title) {
        return builder()
                .parameter(parameter)
                .title(title)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FingerprintParameterReferenceResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder parameter(String parameter);

        public abstract Builder title(String title);

        public abstract FingerprintParameterReferenceResponse build();
    }

}
