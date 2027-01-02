package app.nzyme.core.rest.responses.monitors;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.UUID;
import org.joda.time.DateTime;

@Schema(description = "An exclusion of a monitor.")
@AutoValue
public abstract class MonitorExclusionResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("monitor_uuid")
    public abstract UUID monitorUuid();

    @JsonProperty("name")
    public abstract String name();

    @Nullable
    @JsonProperty("description")
    public abstract String description();

    @JsonProperty("enabled")
    public abstract boolean enabled();

    @Schema(description = "JSON encoded filter definition. What matches it is not counted by the monitor.")
    @JsonProperty("filters")
    public abstract String filters();

    @Nullable
    @Schema(description = "Null for a user who cannot manage the monitor.")
    @JsonProperty("created_by_name")
    public abstract String createdByName();

    @JsonProperty("created_at")
    public abstract DateTime createdAt();

    @JsonProperty("updated_at")
    public abstract DateTime updatedAt();

    public static MonitorExclusionResponse create(UUID uuid,
                                                  UUID monitorUuid,
                                                  String name,
                                                  @Nullable String description,
                                                  boolean enabled,
                                                  String filters,
                                                  @Nullable String createdByName,
                                                  DateTime createdAt,
                                                  DateTime updatedAt) {
        return builder()
                .uuid(uuid)
                .monitorUuid(monitorUuid)
                .name(name)
                .description(description)
                .enabled(enabled)
                .filters(filters)
                .createdByName(createdByName)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_MonitorExclusionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder monitorUuid(UUID monitorUuid);

        public abstract Builder name(String name);

        public abstract Builder description(String description);

        public abstract Builder enabled(boolean enabled);

        public abstract Builder filters(String filters);

        public abstract Builder createdByName(String createdByName);

        public abstract Builder createdAt(DateTime createdAt);

        public abstract Builder updatedAt(DateTime updatedAt);

        public abstract MonitorExclusionResponse build();
    }

}
