package app.nzyme.core.rest.responses.dot11.fingerprints;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;

@AutoValue
public abstract class FingerprintDetailsResponse {

    @JsonProperty("fingerprint")
    public abstract String fingerprint();

    @Schema(description = "False if none of the selected taps reported the parameters of this fingerprint. The lists are empty then.")
    @JsonProperty("parameters_known")
    public abstract boolean parametersKnown();

    @JsonProperty("parameters")
    public abstract List<FingerprintParameterResponse> parameters();

    @JsonProperty("resolutions")
    public abstract List<FingerprintResolutionResponse> resolutions();

    @Schema(description = "The fingerprint and its parameter values in the order they are hashed, as one line of text to pass on, for example to support. Null if the parameters are not known.")
    @JsonProperty("shareable")
    @Nullable
    public abstract String shareable();

    public static FingerprintDetailsResponse create(String fingerprint, boolean parametersKnown, List<FingerprintParameterResponse> parameters, List<FingerprintResolutionResponse> resolutions, @Nullable String shareable) {
        return builder()
                .fingerprint(fingerprint)
                .parametersKnown(parametersKnown)
                .parameters(parameters)
                .resolutions(resolutions)
                .shareable(shareable)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FingerprintDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder fingerprint(String fingerprint);

        public abstract Builder parametersKnown(boolean parametersKnown);

        public abstract Builder parameters(List<FingerprintParameterResponse> parameters);

        public abstract Builder resolutions(List<FingerprintResolutionResponse> resolutions);

        public abstract Builder shareable(@Nullable String shareable);

        public abstract FingerprintDetailsResponse build();
    }

}
