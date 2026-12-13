package app.nzyme.core.rest.responses.dot11.fingerprints;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;

@AutoValue
public abstract class FingerprintComparisonResponse {

    @JsonProperty("left")
    public abstract String left();

    @JsonProperty("right")
    public abstract String right();

    @Schema(description = "False if none of the selected taps reported the parameters of the left fingerprint.")
    @JsonProperty("left_parameters_known")
    public abstract boolean leftParametersKnown();

    @Schema(description = "False if none of the selected taps reported the parameters of the right fingerprint.")
    @JsonProperty("right_parameters_known")
    public abstract boolean rightParametersKnown();

    @Schema(description = "All parameters in the order they are hashed. Empty unless the parameters of both fingerprints are known.")
    @JsonProperty("parameters")
    public abstract List<FingerprintParameterComparisonResponse> parameters();

    @Schema(description = "Empty unless the parameters of both fingerprints are known.")
    @JsonProperty("resolutions")
    public abstract List<FingerprintResolutionComparisonResponse> resolutions();

    @Schema(description = "Both fingerprints with their parameter values in the order they are hashed, one line of text each, to pass on, for example to support. Null unless the parameters of both fingerprints are known.")
    @JsonProperty("shareable")
    @Nullable
    public abstract String shareable();

    public static FingerprintComparisonResponse create(String left, String right, boolean leftParametersKnown, boolean rightParametersKnown, List<FingerprintParameterComparisonResponse> parameters, List<FingerprintResolutionComparisonResponse> resolutions, @Nullable String shareable) {
        return builder()
                .left(left)
                .right(right)
                .leftParametersKnown(leftParametersKnown)
                .rightParametersKnown(rightParametersKnown)
                .parameters(parameters)
                .resolutions(resolutions)
                .shareable(shareable)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FingerprintComparisonResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder left(String left);

        public abstract Builder right(String right);

        public abstract Builder leftParametersKnown(boolean leftParametersKnown);

        public abstract Builder rightParametersKnown(boolean rightParametersKnown);

        public abstract Builder parameters(List<FingerprintParameterComparisonResponse> parameters);

        public abstract Builder resolutions(List<FingerprintResolutionComparisonResponse> resolutions);

        public abstract Builder shareable(@Nullable String shareable);

        public abstract FingerprintComparisonResponse build();
    }

}
