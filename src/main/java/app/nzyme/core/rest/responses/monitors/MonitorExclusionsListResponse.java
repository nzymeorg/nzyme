package app.nzyme.core.rest.responses.monitors;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@AutoValue
public abstract class MonitorExclusionsListResponse {

    @JsonProperty("total")
    public abstract long total();

    @Schema(description = "How many exclusions a monitor can have.")
    @JsonProperty("maximum")
    public abstract int maximum();

    @JsonProperty("exclusions")
    public abstract List<MonitorExclusionResponse> exclusions();

    public static MonitorExclusionsListResponse create(long total,
                                                       int maximum,
                                                       List<MonitorExclusionResponse> exclusions) {
        return builder()
                .total(total)
                .maximum(maximum)
                .exclusions(exclusions)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_MonitorExclusionsListResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder total(long total);

        public abstract Builder maximum(int maximum);

        public abstract Builder exclusions(List<MonitorExclusionResponse> exclusions);

        public abstract MonitorExclusionsListResponse build();
    }

}
