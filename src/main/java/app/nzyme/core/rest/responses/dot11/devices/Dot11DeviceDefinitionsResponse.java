package app.nzyme.core.rest.responses.dot11.devices;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;
import org.joda.time.DateTime;

@AutoValue
public abstract class Dot11DeviceDefinitionsResponse {

    @JsonProperty("connect_enabled")
    public abstract boolean connectEnabled();

    @Schema(description = "If this node holds WiFi device definitions of Nzyme Connect.")
    @JsonProperty("loaded")
    public abstract boolean loaded();

    @Nullable
    @Schema(description = "Level of the definitions of the cluster. Only given to super administrators.")
    @JsonProperty("level")
    public abstract String level();

    @Nullable
    @JsonProperty("version")
    public abstract String version();

    @Nullable
    @JsonProperty("loaded_at")
    public abstract DateTime loadedAt();

    @Schema(description = "Number of all definitions, whatever the filters.")
    @JsonProperty("definition_count")
    public abstract int definitionCount();

    @Schema(description = "Number of all definitions that are marked as a bandit.")
    @JsonProperty("bandit_count")
    public abstract int banditCount();

    @JsonProperty("category_count")
    public abstract int categoryCount();

    @Schema(description = "Definitions of Nzyme Connect that this version of Nzyme cannot use.")
    @JsonProperty("unusable_definitions")
    public abstract int unusableDefinitions();

    @JsonProperty("unusable_rules")
    public abstract int unusableRules();

    @Schema(description = "Number of definitions that match the filters.")
    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("definitions")
    public abstract List<Dot11DeviceDefinitionResponse> definitions();

    public static Dot11DeviceDefinitionsResponse create(boolean connectEnabled,
                                                        boolean loaded,
                                                        @Nullable String level,
                                                        @Nullable String version,
                                                        @Nullable DateTime loadedAt,
                                                        int definitionCount,
                                                        int banditCount,
                                                        int categoryCount,
                                                        int unusableDefinitions,
                                                        int unusableRules,
                                                        long total,
                                                        List<Dot11DeviceDefinitionResponse> definitions) {
        return builder()
                .connectEnabled(connectEnabled)
                .loaded(loaded)
                .level(level)
                .version(version)
                .loadedAt(loadedAt)
                .definitionCount(definitionCount)
                .banditCount(banditCount)
                .categoryCount(categoryCount)
                .unusableDefinitions(unusableDefinitions)
                .unusableRules(unusableRules)
                .total(total)
                .definitions(definitions)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11DeviceDefinitionsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder connectEnabled(boolean connectEnabled);

        public abstract Builder loaded(boolean loaded);

        public abstract Builder level(@Nullable String level);

        public abstract Builder version(@Nullable String version);

        public abstract Builder loadedAt(@Nullable DateTime loadedAt);

        public abstract Builder definitionCount(int definitionCount);

        public abstract Builder banditCount(int banditCount);

        public abstract Builder categoryCount(int categoryCount);

        public abstract Builder unusableDefinitions(int unusableDefinitions);

        public abstract Builder unusableRules(int unusableRules);

        public abstract Builder total(long total);

        public abstract Builder definitions(List<Dot11DeviceDefinitionResponse> definitions);

        public abstract Dot11DeviceDefinitionsResponse build();
    }

}
