package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@Schema(description = "Body for creating or updating an exclusion of a monitor.")
@AutoValue
public abstract class MonitorExclusionRequest {

    @Nullable
    public abstract String name();

    @Nullable
    public abstract String description();

    @Nullable
    public abstract Boolean enabled();

    @Nullable
    public abstract String filters();

    @JsonCreator
    public static MonitorExclusionRequest create(@Schema(description = "Name of the exclusion.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                 @JsonProperty("name") String name,
                                                 @Schema(description = "Optional description of why the exclusion exists.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                 @JsonProperty("description") String description,
                                                 @Schema(description = "Whether the exclusion is active. Defaults to true. Only read when creating.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                 @JsonProperty("enabled") Boolean enabled,
                                                 @Schema(description = "JSON encoded filter definition as produced by the web interface filter builder, on the fields of the monitor type.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                 @JsonProperty("filters") String filters) {
        return builder()
                .name(name)
                .description(description)
                .enabled(enabled)
                .filters(filters)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_MonitorExclusionRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder name(String name);
        public abstract Builder description(String description);
        public abstract Builder enabled(Boolean enabled);
        public abstract Builder filters(String filters);
        public abstract MonitorExclusionRequest build();
    }

}
