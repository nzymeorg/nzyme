package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;

@Schema(description = "Body for changing the taps of a monitor.")
@AutoValue
public abstract class UpdateMonitorTapsRequest {

    @Nullable
    public abstract List<String> taps();

    @JsonCreator
    public static UpdateMonitorTapsRequest create(@Schema(description = "Tap UUIDs the monitor runs against. Omit for all taps the calling user can access.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                  @JsonProperty("taps") List<String> taps) {
        return builder()
                .taps(taps)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_UpdateMonitorTapsRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder taps(List<String> taps);
        public abstract UpdateMonitorTapsRequest build();
    }

}
