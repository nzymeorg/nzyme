package app.nzyme.core.rest.responses.monitors;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@Schema(description = "What a monitor has from its definition of Nzyme Connect.")
@AutoValue
public abstract class MonitorConnectDetailsResponse {

    @Schema(description = "ID of the monitor definition of Nzyme Connect.")
    @JsonProperty("id")
    public abstract String id();

    @Nullable
    @JsonProperty("category")
    public abstract String category();

    @Nullable
    @Schema(description = "Level of the definition. Only given to super administrators.")
    @JsonProperty("level")
    public abstract String level();

    @Nullable
    @Schema(description = "What to do when the monitor triggers.")
    @JsonProperty("guidance")
    public abstract String guidance();

    @Schema(description = "If the cluster currently gets the definition from Nzyme Connect. A monitor without its definition is not evaluated.")
    @JsonProperty("available")
    public abstract boolean available();

    @Schema(description = "If Nzyme Connect is set up for the cluster. Without it, no monitor from Nzyme Connect is available.")
    @JsonProperty("connect_enabled")
    public abstract boolean connectEnabled();

    @Schema(description = "If Nzyme Connect changed the definition to a monitor type or filters that this version "
            + "of Nzyme does not have. The monitor is evaluated with the name, description and filters it last "
            + "followed and follows the definition again after Nzyme was upgraded.")
    @JsonProperty("needs_newer_version")
    public abstract boolean needsNewerVersion();

    @Nullable
    @JsonProperty("default_trigger_condition")
    public abstract Integer defaultTriggerCondition();

    @Nullable
    @JsonProperty("default_interval")
    public abstract Integer defaultInterval();

    @Nullable
    @JsonProperty("default_lookback")
    public abstract Integer defaultLookback();

    @Schema(description = "If trigger condition, interval or lookback were changed for this monitor. They then no longer follow the definition.")
    @JsonProperty("defaults_customized")
    public abstract boolean defaultsCustomized();

    @Nullable
    @Schema(description = "If monitors of the definition raise alerts unless it is set otherwise for the monitor.")
    @JsonProperty("default_alerting_enabled")
    public abstract Boolean defaultAlertingEnabled();

    @Schema(description = "If alerting was set for this monitor to something else than the definition has. It then no longer follows the definition.")
    @JsonProperty("alerting_customized")
    public abstract boolean alertingCustomized();

    public static MonitorConnectDetailsResponse create(String id,
                                                       @Nullable String category,
                                                       @Nullable String level,
                                                       @Nullable String guidance,
                                                       boolean available,
                                                       boolean connectEnabled,
                                                       boolean needsNewerVersion,
                                                       @Nullable Integer defaultTriggerCondition,
                                                       @Nullable Integer defaultInterval,
                                                       @Nullable Integer defaultLookback,
                                                       boolean defaultsCustomized,
                                                       @Nullable Boolean defaultAlertingEnabled,
                                                       boolean alertingCustomized) {
        return builder()
                .id(id)
                .category(category)
                .level(level)
                .guidance(guidance)
                .available(available)
                .connectEnabled(connectEnabled)
                .needsNewerVersion(needsNewerVersion)
                .defaultTriggerCondition(defaultTriggerCondition)
                .defaultInterval(defaultInterval)
                .defaultLookback(defaultLookback)
                .defaultsCustomized(defaultsCustomized)
                .defaultAlertingEnabled(defaultAlertingEnabled)
                .alertingCustomized(alertingCustomized)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_MonitorConnectDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(String id);

        public abstract Builder category(String category);

        public abstract Builder level(String level);

        public abstract Builder guidance(String guidance);

        public abstract Builder available(boolean available);

        public abstract Builder connectEnabled(boolean connectEnabled);

        public abstract Builder needsNewerVersion(boolean needsNewerVersion);

        public abstract Builder defaultTriggerCondition(Integer defaultTriggerCondition);

        public abstract Builder defaultInterval(Integer defaultInterval);

        public abstract Builder defaultLookback(Integer defaultLookback);

        public abstract Builder defaultsCustomized(boolean defaultsCustomized);

        public abstract Builder defaultAlertingEnabled(Boolean defaultAlertingEnabled);

        public abstract Builder alertingCustomized(boolean alertingCustomized);

        public abstract MonitorConnectDetailsResponse build();
    }

}
