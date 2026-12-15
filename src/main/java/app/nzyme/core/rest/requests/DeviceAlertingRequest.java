package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;
import java.util.UUID;

@Schema(description = "Body for setting whether a vampire definition or a category of them raises alerts.")
@AutoValue
public abstract class DeviceAlertingRequest {

    @Nullable
    public abstract Boolean enabled();

    @Nullable
    public abstract String scope();

    @Nullable
    public abstract List<UUID> segments();

    @JsonCreator
    public static DeviceAlertingRequest create(@Schema(description = "true to alert, false to never alert. Null removes the setting: a definition then follows its category again.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                               @JsonProperty("enabled") Boolean enabled,
                                               @Schema(description = "ALL to alert wherever the device shows up, SEGMENTS to alert only for assets with an address in one of the given segments. Defaults to ALL.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                               @JsonProperty("scope") String scope,
                                               @Schema(description = "UUIDs of the segments, for the scope SEGMENTS.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                               @JsonProperty("segments") List<UUID> segments) {
        return builder()
                .enabled(enabled)
                .scope(scope)
                .segments(segments)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceAlertingRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder enabled(Boolean enabled);
        public abstract Builder scope(String scope);
        public abstract Builder segments(List<UUID> segments);
        public abstract DeviceAlertingRequest build();
    }

}
