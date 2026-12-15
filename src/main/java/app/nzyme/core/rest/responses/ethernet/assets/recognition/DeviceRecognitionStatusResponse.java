package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

@AutoValue
public abstract class DeviceRecognitionStatusResponse {

    @JsonProperty("available")
    public abstract boolean available();

    @Schema(description = "Identifies the release of the device definitions. It changes with every release and "
            + "says nothing about their order.")
    @Nullable
    @JsonProperty("version")
    public abstract String version();

    @Schema(description = "Which of the device definitions this cluster receives: free, protect or mission.")
    @Nullable
    @JsonProperty("level")
    public abstract String level();

    @Nullable
    @JsonProperty("loaded_at")
    public abstract DateTime loadedAt();

    @JsonProperty("definitions")
    public abstract int definitions();

    @JsonProperty("categories")
    public abstract int categories();

    @JsonProperty("vampires")
    public abstract int vampires();

    @JsonProperty("unusable_definitions")
    public abstract int unusableDefinitions();

    @JsonProperty("due_assets")
    public abstract long dueAssets();

    @Nullable
    @JsonProperty("oldest_due_since")
    public abstract DateTime oldestDueSince();

    @Schema(description = "When an asset of the tenant was evaluated most recently. Missing if none was evaluated yet.")
    @Nullable
    @JsonProperty("last_evaluated_at")
    public abstract DateTime lastEvaluatedAt();

    @Schema(description = "When this node last looked for assets to evaluate. Missing if it has not done so since it started.")
    @Nullable
    @JsonProperty("last_run_at")
    public abstract DateTime lastRunAt();

    public static DeviceRecognitionStatusResponse create(boolean available, String version, String level, DateTime loadedAt, int definitions, int categories, int vampires, int unusableDefinitions, long dueAssets, DateTime oldestDueSince, DateTime lastEvaluatedAt, DateTime lastRunAt) {
        return builder()
                .available(available)
                .version(version)
                .level(level)
                .loadedAt(loadedAt)
                .definitions(definitions)
                .categories(categories)
                .vampires(vampires)
                .unusableDefinitions(unusableDefinitions)
                .dueAssets(dueAssets)
                .oldestDueSince(oldestDueSince)
                .lastEvaluatedAt(lastEvaluatedAt)
                .lastRunAt(lastRunAt)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceRecognitionStatusResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder available(boolean available);
        public abstract Builder version(String version);
        public abstract Builder level(String level);
        public abstract Builder loadedAt(DateTime loadedAt);
        public abstract Builder definitions(int definitions);
        public abstract Builder categories(int categories);
        public abstract Builder vampires(int vampires);
        public abstract Builder unusableDefinitions(int unusableDefinitions);
        public abstract Builder dueAssets(long dueAssets);
        public abstract Builder oldestDueSince(DateTime oldestDueSince);
        public abstract Builder lastEvaluatedAt(DateTime lastEvaluatedAt);
        public abstract Builder lastRunAt(DateTime lastRunAt);
        public abstract DeviceRecognitionStatusResponse build();
    }

}
