package app.nzyme.core.rest.responses.dot11.fingerprints;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@AutoValue
public abstract class FingerprintResolutionComparisonResponse {

    @JsonProperty("resolution")
    public abstract String resolution();

    @JsonProperty("title")
    public abstract String title();

    @Schema(description = "The left fingerprint at this resolution.")
    @JsonProperty("left")
    public abstract String left();

    @Schema(description = "The right fingerprint at this resolution.")
    @JsonProperty("right")
    public abstract String right();

    @JsonProperty("matches")
    public abstract boolean matches();

    @Schema(description = "Parameters this resolution leaves out.")
    @JsonProperty("excluded_parameters")
    public abstract List<FingerprintParameterReferenceResponse> excludedParameters();

    @Schema(description = "Fields this resolution leaves out of parameters that it does not leave out as a whole.")
    @JsonProperty("excluded_fields")
    public abstract List<FingerprintExcludedFieldsResponse> excludedFields();

    public static FingerprintResolutionComparisonResponse create(String resolution, String title, String left, String right, boolean matches, List<FingerprintParameterReferenceResponse> excludedParameters, List<FingerprintExcludedFieldsResponse> excludedFields) {
        return builder()
                .resolution(resolution)
                .title(title)
                .left(left)
                .right(right)
                .matches(matches)
                .excludedParameters(excludedParameters)
                .excludedFields(excludedFields)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FingerprintResolutionComparisonResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder resolution(String resolution);

        public abstract Builder title(String title);

        public abstract Builder left(String left);

        public abstract Builder right(String right);

        public abstract Builder matches(boolean matches);

        public abstract Builder excludedParameters(List<FingerprintParameterReferenceResponse> excludedParameters);

        public abstract Builder excludedFields(List<FingerprintExcludedFieldsResponse> excludedFields);

        public abstract FingerprintResolutionComparisonResponse build();
    }

}
