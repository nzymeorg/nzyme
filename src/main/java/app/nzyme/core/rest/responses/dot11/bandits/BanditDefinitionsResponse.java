package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class BanditDefinitionsResponse {

    @Schema(description = "Whether this cluster is set up for Nzyme Connect.")
    @JsonProperty("connect_enabled")
    public abstract boolean connectEnabled();

    @Schema(description = "Whether the tenant detects bandits from Nzyme Connect. If not, the definitions from "
            + "Nzyme Connect are left out of the list.")
    @JsonProperty("connect_detection_enabled")
    public abstract boolean connectDetectionEnabled();

    @Schema(description = "Whether this node holds bandit definitions from Nzyme Connect.")
    @JsonProperty("loaded")
    public abstract boolean loaded();

    @Nullable
    @Schema(description = "Level of the definitions from Nzyme Connect: free, defend or mission. Only given to super administrators.")
    @JsonProperty("level")
    public abstract String level();

    @Nullable
    @Schema(description = "Version of the definitions from Nzyme Connect, a hash that changes with every release.")
    @JsonProperty("version")
    public abstract String version();

    @Nullable
    @JsonProperty("loaded_at")
    public abstract DateTime loadedAt();

    @Schema(description = "Number of definitions from Nzyme Connect in the list, before filters.")
    @JsonProperty("connect_definitions")
    public abstract int connectDefinitions();

    @Schema(description = "Number of custom bandits of the tenant, before filters.")
    @JsonProperty("custom_definitions")
    public abstract int customDefinitions();

    @JsonProperty("unusable_definitions")
    public abstract int unusableDefinitions();

    @JsonProperty("unusable_rules")
    public abstract int unusableRules();

    @Schema(description = "Number of definitions that match the filters.")
    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("definitions")
    public abstract List<BanditDefinitionResponse> definitions();

    public static BanditDefinitionsResponse create(boolean connectEnabled,
                                                   boolean connectDetectionEnabled,
                                                   boolean loaded,
                                                   @Nullable String level,
                                                   @Nullable String version,
                                                   @Nullable DateTime loadedAt,
                                                   int connectDefinitions,
                                                   int customDefinitions,
                                                   int unusableDefinitions,
                                                   int unusableRules,
                                                   long total,
                                                   List<BanditDefinitionResponse> definitions) {
        return builder()
                .connectEnabled(connectEnabled)
                .connectDetectionEnabled(connectDetectionEnabled)
                .loaded(loaded)
                .level(level)
                .version(version)
                .loadedAt(loadedAt)
                .connectDefinitions(connectDefinitions)
                .customDefinitions(customDefinitions)
                .unusableDefinitions(unusableDefinitions)
                .unusableRules(unusableRules)
                .total(total)
                .definitions(definitions)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditDefinitionsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder connectEnabled(boolean connectEnabled);

        public abstract Builder connectDetectionEnabled(boolean connectDetectionEnabled);

        public abstract Builder loaded(boolean loaded);

        public abstract Builder level(@Nullable String level);

        public abstract Builder version(@Nullable String version);

        public abstract Builder loadedAt(@Nullable DateTime loadedAt);

        public abstract Builder connectDefinitions(int connectDefinitions);

        public abstract Builder customDefinitions(int customDefinitions);

        public abstract Builder unusableDefinitions(int unusableDefinitions);

        public abstract Builder unusableRules(int unusableRules);

        public abstract Builder total(long total);

        public abstract Builder definitions(List<BanditDefinitionResponse> definitions);

        public abstract BanditDefinitionsResponse build();
    }

}
