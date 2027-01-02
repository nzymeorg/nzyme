package app.nzyme.core.rest.responses.monitors;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.UUID;
import org.joda.time.DateTime;

@Schema(description = "A monitor definition of Nzyme Connect and what the tenant did with it.")
@AutoValue
public abstract class ConnectMonitorDefinitionResponse {

    @JsonProperty("id")
    public abstract String id();

    @JsonProperty("name")
    public abstract String name();

    @Nullable
    @JsonProperty("description")
    public abstract String description();

    @Nullable
    @Schema(description = "What to do when the monitor triggers.")
    @JsonProperty("guidance")
    public abstract String guidance();

    @Nullable
    @JsonProperty("category")
    public abstract String category();

    @Nullable
    @Schema(description = "Level of the definition. Only given to super administrators.")
    @JsonProperty("level")
    public abstract String level();

    @Schema(description = "Monitor type.")
    @JsonProperty("type")
    public abstract String type();

    @Nullable
    @Schema(description = "JSON encoded filter definition. Not set for a definition that needs a newer version of "
            + "Nzyme and that the tenant has no monitor of.")
    @JsonProperty("filters")
    public abstract String filters();

    @JsonProperty("trigger_condition")
    public abstract int triggerCondition();

    @Schema(description = "Minutes.")
    @JsonProperty("interval")
    public abstract int interval();

    @Schema(description = "Minutes.")
    @JsonProperty("lookback")
    public abstract int lookback();

    @Schema(description = "If the monitor of the tenant raises an alert when it triggers. Without a monitor, what "
            + "a monitor of the definition starts with.")
    @JsonProperty("alerting_enabled")
    public abstract boolean alertingEnabled();

    @Nullable
    @Schema(description = "When the definition was added to Nzyme Connect.")
    @JsonProperty("added_at")
    public abstract DateTime addedAt();

    @Schema(description = "If Nzyme Connect provides the definition at the moment. Without it, the entry is a "
            + "monitor of the tenant that is kept but not evaluated.")
    @JsonProperty("provided")
    public abstract boolean provided();

    @Schema(description = "If this node has the definition and can use it. A node that is behind the others can "
            + "know that Nzyme Connect provides a monitor without having its definition. The entry then describes "
            + "the monitor of the tenant.")
    @JsonProperty("definition_available")
    public abstract boolean definitionAvailable();

    @Schema(description = "If Nzyme Connect provides the definition with a monitor type or filters that this "
            + "version of Nzyme does not have. Such a definition cannot be enabled. A monitor that was enabled "
            + "before keeps running with the name, description and filters it last followed, and the entry "
            + "describes that monitor.")
    @JsonProperty("needs_newer_version")
    public abstract boolean needsNewerVersion();

    @Nullable
    @Schema(description = "The monitor of the tenant for this definition, if it was ever enabled.")
    @JsonProperty("monitor_uuid")
    public abstract UUID monitorUuid();

    @Schema(description = "If the tenant has an enabled monitor of this definition.")
    @JsonProperty("enabled")
    public abstract boolean enabled();

    @Nullable
    @Schema(description = "If the monitor of the tenant is alerted. Not set without a monitor.")
    @JsonProperty("alerted")
    public abstract Boolean alerted();

    @Nullable
    @Schema(description = "If the last run of the monitor of the tenant was stopped at the time limit and counted "
            + "nothing. Not set without a monitor.")
    @JsonProperty("evaluation_timed_out")
    public abstract Boolean evaluationTimedOut();

    public static ConnectMonitorDefinitionResponse create(String id,
                                                          String name,
                                                          @Nullable String description,
                                                          @Nullable String guidance,
                                                          @Nullable String category,
                                                          @Nullable String level,
                                                          String type,
                                                          @Nullable String filters,
                                                          int triggerCondition,
                                                          int interval,
                                                          int lookback,
                                                          boolean alertingEnabled,
                                                          @Nullable DateTime addedAt,
                                                          boolean provided,
                                                          boolean definitionAvailable,
                                                          boolean needsNewerVersion,
                                                          @Nullable UUID monitorUuid,
                                                          boolean enabled,
                                                          @Nullable Boolean alerted,
                                                          @Nullable Boolean evaluationTimedOut) {
        return builder()
                .id(id)
                .name(name)
                .description(description)
                .guidance(guidance)
                .category(category)
                .level(level)
                .type(type)
                .filters(filters)
                .triggerCondition(triggerCondition)
                .interval(interval)
                .lookback(lookback)
                .alertingEnabled(alertingEnabled)
                .addedAt(addedAt)
                .provided(provided)
                .definitionAvailable(definitionAvailable)
                .needsNewerVersion(needsNewerVersion)
                .monitorUuid(monitorUuid)
                .enabled(enabled)
                .alerted(alerted)
                .evaluationTimedOut(evaluationTimedOut)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_ConnectMonitorDefinitionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(String id);

        public abstract Builder name(String name);

        public abstract Builder description(String description);

        public abstract Builder guidance(String guidance);

        public abstract Builder category(String category);

        public abstract Builder level(String level);

        public abstract Builder type(String type);

        public abstract Builder filters(String filters);

        public abstract Builder triggerCondition(int triggerCondition);

        public abstract Builder interval(int interval);

        public abstract Builder lookback(int lookback);

        public abstract Builder alertingEnabled(boolean alertingEnabled);

        public abstract Builder addedAt(DateTime addedAt);

        public abstract Builder monitorUuid(UUID monitorUuid);

        public abstract Builder enabled(boolean enabled);

        public abstract Builder provided(boolean provided);

        public abstract Builder definitionAvailable(boolean definitionAvailable);

        public abstract Builder needsNewerVersion(boolean needsNewerVersion);

        public abstract Builder alerted(Boolean alerted);

        public abstract Builder evaluationTimedOut(Boolean evaluationTimedOut);

        public abstract ConnectMonitorDefinitionResponse build();
    }

}
