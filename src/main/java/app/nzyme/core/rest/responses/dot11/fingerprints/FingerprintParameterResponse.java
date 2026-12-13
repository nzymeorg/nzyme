package app.nzyme.core.rest.responses.dot11.fingerprints;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;

@AutoValue
public abstract class FingerprintParameterResponse {

    @JsonProperty("parameter")
    public abstract String parameter();

    @JsonProperty("title")
    public abstract String title();

    @Schema(description = "The bytes of the parameter as they are hashed, in hexadecimal.")
    @JsonProperty("value")
    public abstract String value();

    @Schema(description = "The value in readable form, for parameters that have one.")
    @JsonProperty("summary")
    @Nullable
    public abstract String summary();

    @Schema(description = "The fields decoded from the value.")
    @JsonProperty("fields")
    public abstract List<FingerprintFieldResponse> fields();

    public static FingerprintParameterResponse create(String parameter, String title, String value, @Nullable String summary, List<FingerprintFieldResponse> fields) {
        return builder()
                .parameter(parameter)
                .title(title)
                .value(value)
                .summary(summary)
                .fields(fields)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FingerprintParameterResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder parameter(String parameter);

        public abstract Builder title(String title);

        public abstract Builder value(String value);

        public abstract Builder summary(@Nullable String summary);

        public abstract Builder fields(List<FingerprintFieldResponse> fields);

        public abstract FingerprintParameterResponse build();
    }

}
