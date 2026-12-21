package app.nzyme.core.rest.responses.dot11.fingerprints;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;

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

    @Schema(description = "The resolutions at which the two fingerprints do not differ in this field.")
    @JsonProperty("left_out_at")
    public abstract List<String> leftOutAt();

    public static FingerprintFieldComparisonResponse create(String name, @Nullable String left, @Nullable String right, List<String> leftOutAt) {
        return builder()
                .name(name)
                .left(left)
                .right(right)
                .leftOutAt(leftOutAt)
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

        public abstract Builder leftOutAt(List<String> leftOutAt);

        public abstract FingerprintFieldComparisonResponse build();
    }

}
