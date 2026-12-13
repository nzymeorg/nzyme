package app.nzyme.core.rest.responses.dot11.fingerprints;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@AutoValue
public abstract class FingerprintFieldComparisonResponse {

    @JsonProperty("name")
    public abstract String name();

    @Schema(description = "Null if the left fingerprint does not have this field.")
    @JsonProperty("left")
    @Nullable
    public abstract String left();

    @Schema(description = "Null if the right fingerprint does not have this field.")
    @JsonProperty("right")
    @Nullable
    public abstract String right();

    public static FingerprintFieldComparisonResponse create(String name, @Nullable String left, @Nullable String right) {
        return builder()
                .name(name)
                .left(left)
                .right(right)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FingerprintFieldComparisonResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder name(String name);

        public abstract Builder left(@Nullable String left);

        public abstract Builder right(@Nullable String right);

        public abstract FingerprintFieldComparisonResponse build();
    }

}
