package app.nzyme.core.rest.responses.monitors;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

@AutoValue
public abstract class ConnectMonitorDefinitionMatchesResponse {

    @Schema(description = "Number of results the filters of the definition match in the time window.")
    @JsonProperty("matches")
    public abstract long matches();

    @Schema(description = "Length of the time window in minutes, ending now.")
    @JsonProperty("minutes")
    public abstract int minutes();

    public static ConnectMonitorDefinitionMatchesResponse create(long matches,
                                                                 int minutes) {
        return builder()
                .matches(matches)
                .minutes(minutes)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_ConnectMonitorDefinitionMatchesResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder matches(long matches);

        public abstract Builder minutes(int minutes);

        public abstract ConnectMonitorDefinitionMatchesResponse build();
    }

}
