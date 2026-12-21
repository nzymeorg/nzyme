package app.nzyme.core.rest.responses.dot11.fingerprints;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;

@AutoValue
public abstract class FingerprintParameterComparisonResponse {

    @JsonProperty("parameter")
    public abstract String parameter();

    @JsonProperty("title")
    public abstract String title();

    @JsonProperty("differs")
    public abstract boolean differs();

    @Schema(description = "The bytes of the parameter as they are hashed, in hexadecimal.")
    @JsonProperty("left_value")
    public abstract String leftValue();

    @Schema(description = "The bytes of the parameter as they are hashed, in hexadecimal.")
    @JsonProperty("right_value")
    public abstract String rightValue();

    @JsonProperty("left_summary")
    @Nullable
    public abstract String leftSummary();

    @JsonProperty("right_summary")
    @Nullable
    public abstract String rightSummary();

    @Schema(description = "The decoded fields whose values differ. Empty for a parameter that has no fields.")
    @JsonProperty("differing_fields")
    public abstract List<FingerprintFieldComparisonResponse> differingFields();

    @Schema(description = "The resolutions at which the two fingerprints do not differ in this parameter.")
    @JsonProperty("left_out_at")
    public abstract List<String> leftOutAt();

    public static FingerprintParameterComparisonResponse create(String parameter, String title, boolean differs, String leftValue, String rightValue, @Nullable String leftSummary, @Nullable String rightSummary, List<FingerprintFieldComparisonResponse> differingFields, List<String> leftOutAt) {
        return builder()
                .parameter(parameter)
                .title(title)
                .differs(differs)
                .leftValue(leftValue)
                .rightValue(rightValue)
                .leftSummary(leftSummary)
                .rightSummary(rightSummary)
                .differingFields(differingFields)
                .leftOutAt(leftOutAt)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FingerprintParameterComparisonResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder parameter(String parameter);

        public abstract Builder title(String title);

        public abstract Builder differs(boolean differs);

        public abstract Builder leftValue(String leftValue);

        public abstract Builder rightValue(String rightValue);

        public abstract Builder leftSummary(@Nullable String leftSummary);

        public abstract Builder rightSummary(@Nullable String rightSummary);

        public abstract Builder differingFields(List<FingerprintFieldComparisonResponse> differingFields);

        public abstract Builder leftOutAt(List<String> leftOutAt);

        public abstract FingerprintParameterComparisonResponse build();
    }

}
