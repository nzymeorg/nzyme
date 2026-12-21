package app.nzyme.core.rest.responses.dot11.fingerprints;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@AutoValue
public abstract class FingerprintResolutionResponse {

    @JsonProperty("resolution")
    public abstract String resolution();

    @JsonProperty("title")
    public abstract String title();

    @Schema(description = "The fingerprint at this resolution. At the HIGH resolution, it is the fingerprint itself.")
    @JsonProperty("fingerprint")
    public abstract String fingerprint();

    @Schema(description = "Parameters this resolution leaves out.")
    @JsonProperty("excluded_parameters")
    public abstract List<FingerprintParameterReferenceResponse> excludedParameters();

    @Schema(description = "Fields this resolution leaves out of parameters that it does not leave out as a whole.")
    @JsonProperty("excluded_fields")
    public abstract List<FingerprintExcludedFieldsResponse> excludedFields();

    public static FingerprintResolutionResponse create(String resolution, String title, String fingerprint, List<FingerprintParameterReferenceResponse> excludedParameters, List<FingerprintExcludedFieldsResponse> excludedFields) {
        return builder()
                .resolution(resolution)
                .title(title)
                .fingerprint(fingerprint)
                .excludedParameters(excludedParameters)
                .excludedFields(excludedFields)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FingerprintResolutionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder resolution(String resolution);

        public abstract Builder title(String title);

        public abstract Builder fingerprint(String fingerprint);

        public abstract Builder excludedParameters(List<FingerprintParameterReferenceResponse> excludedParameters);

        public abstract Builder excludedFields(List<FingerprintExcludedFieldsResponse> excludedFields);

        public abstract FingerprintResolutionResponse build();
    }

}
