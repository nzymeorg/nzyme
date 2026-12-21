package app.nzyme.core.rest.responses.dot11.fingerprints;

import app.nzyme.core.dot11.fingerprints.FingerprintParameter;
import app.nzyme.core.dot11.fingerprints.FingerprintResolution;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import com.google.common.collect.Lists;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@AutoValue
public abstract class FingerprintExcludedFieldsResponse {

    @JsonProperty("parameter")
    public abstract String parameter();

    @JsonProperty("title")
    public abstract String title();

    @Schema(description = "The names of the fields.")
    @JsonProperty("fields")
    public abstract List<String> fields();

    public static List<FingerprintExcludedFieldsResponse> of(FingerprintResolution resolution) {
        List<FingerprintExcludedFieldsResponse> response = Lists.newArrayList();
        for (FingerprintParameter parameter : FingerprintParameter.values()) {
            List<String> fields = resolution.excludedFields().stream()
                    .filter(field -> field.parameter() == parameter)
                    .map(FingerprintResolution.ExcludedField::title)
                    .toList();

            if (!fields.isEmpty()) {
                response.add(create(parameter.id(), parameter.title(), fields));
            }
        }

        return response;
    }

    public static FingerprintExcludedFieldsResponse create(String parameter, String title, List<String> fields) {
        return builder()
                .parameter(parameter)
                .title(title)
                .fields(fields)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FingerprintExcludedFieldsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder parameter(String parameter);

        public abstract Builder title(String title);

        public abstract Builder fields(List<String> fields);

        public abstract FingerprintExcludedFieldsResponse build();
    }

}
