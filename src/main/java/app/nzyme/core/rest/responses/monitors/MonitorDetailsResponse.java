package app.nzyme.core.rest.responses.monitors;

import app.nzyme.core.rest.responses.metrics.TimerResponse;
import app.nzyme.core.rest.responses.taps.TapHighLevelInformationDetailsResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;
import java.util.UUID;

@AutoValue
public abstract class MonitorDetailsResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("organization_id")
    public abstract UUID organizationId();

    @JsonProperty("tenant_id")
    public abstract UUID tenantId();

    @JsonProperty("enabled")
    public abstract boolean enabled();

    @JsonProperty("type")
    public abstract String type();

    @JsonProperty("name")
    public abstract String name();

    @Nullable
    @JsonProperty("description")
    public abstract String description();

    @Nullable
    @JsonProperty("taps")
    public abstract List<UUID> taps();

    @Nullable
    @JsonProperty("location_id")
    public abstract UUID locationId();

    @Nullable
    @JsonProperty("location_name")
    public abstract String locationName();

    @JsonProperty("trigger_condition")
    public abstract int triggerCondition();

    @JsonProperty("interval")
    public abstract int interval();

    @JsonProperty("lookback")
    public abstract int lookback();

    @JsonProperty("filters")
    public abstract String filters();

    @Schema(description = "If the monitor triggered within its last interval. A monitor with alerting disabled "
            + "triggers without raising an alert.")
    @JsonProperty("alerted")
    public abstract boolean alerted();

    @Schema(description = "If the monitor raises an alert when it triggers.")
    @JsonProperty("alerting_enabled")
    public abstract boolean alertingEnabled();

    @JsonProperty("status")
    public abstract String status();

    @Nullable
    @JsonProperty("last_run")
    public abstract DateTime lastRun();

    @Schema(description = "If the last run did not finish within the time limit of an evaluation. Such a run "
            + "counted nothing and raised no alert.")
    @JsonProperty("evaluation_timed_out")
    public abstract boolean evaluationTimedOut();

    @Nullable
    @JsonProperty("last_event")
    public abstract DateTime lastEvent();

    @JsonProperty("created_at")
    public abstract DateTime createdAt();

    @JsonProperty("updated_at")
    public abstract DateTime updatedAt();

    @JsonProperty("partial_data")
    public abstract boolean partialData();

    @Schema(description = "CUSTOM for a monitor a user created, CONNECT for the monitor of a monitor definition "
            + "of Nzyme Connect.")
    @JsonProperty("source")
    public abstract String source();

    @Nullable
    @Schema(description = "When the monitor was last switched on. It is not evaluated for the time before.")
    @JsonProperty("enabled_at")
    public abstract DateTime enabledAt();

    @Nullable
    @Schema(description = "Only for monitors from Nzyme Connect.")
    @JsonProperty("connect")
    public abstract MonitorConnectDetailsResponse connect();

    @Nullable
    @Schema(description = "JSON encoded filter definition the monitor counts with: its filters without what its "
            + "enabled exclusions match. Null in lists.")
    @JsonProperty("effective_filters")
    public abstract String effectiveFilters();

    @Nullable
    @Schema(description = "Number of exclusions of the monitor. Null in lists.")
    @JsonProperty("exclusion_count")
    public abstract Integer exclusionCount();

    public static MonitorDetailsResponse create(UUID uuid, UUID organizationId, UUID tenantId, boolean enabled, String type, String name, String description, List<UUID> taps, UUID locationId, String locationName, int triggerCondition, int interval, int lookback, String filters, boolean alerted, boolean alertingEnabled, String status, DateTime lastRun, boolean evaluationTimedOut, DateTime lastEvent, DateTime createdAt, DateTime updatedAt, boolean partialData, String source, @Nullable DateTime enabledAt, @Nullable MonitorConnectDetailsResponse connect, @Nullable String effectiveFilters, @Nullable Integer exclusionCount) {
        return builder()
                .uuid(uuid)
                .organizationId(organizationId)
                .tenantId(tenantId)
                .enabled(enabled)
                .type(type)
                .name(name)
                .description(description)
                .taps(taps)
                .locationId(locationId)
                .locationName(locationName)
                .triggerCondition(triggerCondition)
                .interval(interval)
                .lookback(lookback)
                .filters(filters)
                .alerted(alerted)
                .alertingEnabled(alertingEnabled)
                .status(status)
                .lastRun(lastRun)
                .evaluationTimedOut(evaluationTimedOut)
                .lastEvent(lastEvent)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .partialData(partialData)
                .source(source)
                .enabledAt(enabledAt)
                .connect(connect)
                .effectiveFilters(effectiveFilters)
                .exclusionCount(exclusionCount)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_MonitorDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder organizationId(UUID organizationId);

        public abstract Builder tenantId(UUID tenantId);

        public abstract Builder enabled(boolean enabled);

        public abstract Builder type(String type);

        public abstract Builder name(String name);

        public abstract Builder description(String description);

        public abstract Builder taps(List<UUID> taps);

        public abstract Builder locationId(UUID locationId);

        public abstract Builder locationName(String locationName);

        public abstract Builder triggerCondition(int triggerCondition);

        public abstract Builder interval(int interval);

        public abstract Builder lookback(int lookback);

        public abstract Builder filters(String filters);

        public abstract Builder alerted(boolean alerted);

        public abstract Builder alertingEnabled(boolean alertingEnabled);

        public abstract Builder status(String status);

        public abstract Builder lastRun(DateTime lastRun);

        public abstract Builder evaluationTimedOut(boolean evaluationTimedOut);

        public abstract Builder lastEvent(DateTime lastEvent);

        public abstract Builder createdAt(DateTime createdAt);

        public abstract Builder updatedAt(DateTime updatedAt);

        public abstract Builder partialData(boolean partialData);

        public abstract Builder source(String source);

        public abstract Builder enabledAt(DateTime enabledAt);

        public abstract Builder connect(MonitorConnectDetailsResponse connect);

        public abstract Builder effectiveFilters(String effectiveFilters);

        public abstract Builder exclusionCount(Integer exclusionCount);

        public abstract MonitorDetailsResponse build();
    }
}
