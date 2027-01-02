package app.nzyme.core.rest.responses.monitors;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;
import org.joda.time.DateTime;

@AutoValue
public abstract class ConnectMonitorDefinitionsResponse {

    @JsonProperty("connect_enabled")
    public abstract boolean connectEnabled();

    @Schema(description = "If this node holds monitor definitions of Nzyme Connect.")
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

    @Schema(description = "Number of all definitions of the subsystem, whatever the filters.")
    @JsonProperty("definition_count")
    public abstract int definitionCount();

    @Schema(description = "Number of definitions of the subsystem that the tenant has an enabled monitor of.")
    @JsonProperty("enabled_count")
    public abstract int enabledCount();

    @Schema(description = "Definitions of all subsystems that this node could not read.")
    @JsonProperty("unusable_definitions")
    public abstract int unusableDefinitions();

    @Schema(description = "Entries of this subsystem that need a newer version of Nzyme: definitions that cannot "
            + "be enabled and monitors of the tenant that no longer follow their definition. They are part of the "
            + "list.")
    @JsonProperty("unsupported_definitions")
    public abstract int unsupportedDefinitions();

    @Schema(description = "Number of definitions that match the filters.")
    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("definitions")
    public abstract List<ConnectMonitorDefinitionResponse> definitions();

    public static ConnectMonitorDefinitionsResponse create(boolean connectEnabled,
                                                           boolean loaded,
                                                           @Nullable String level,
                                                           @Nullable String version,
                                                           @Nullable DateTime loadedAt,
                                                           int definitionCount,
                                                           int enabledCount,
                                                           int unusableDefinitions,
                                                           int unsupportedDefinitions,
                                                           long total,
                                                           List<ConnectMonitorDefinitionResponse> definitions) {
        return builder()
                .connectEnabled(connectEnabled)
                .loaded(loaded)
                .level(level)
                .version(version)
                .loadedAt(loadedAt)
                .definitionCount(definitionCount)
                .enabledCount(enabledCount)
                .unusableDefinitions(unusableDefinitions)
                .unsupportedDefinitions(unsupportedDefinitions)
                .total(total)
                .definitions(definitions)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_ConnectMonitorDefinitionsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder connectEnabled(boolean connectEnabled);

        public abstract Builder loaded(boolean loaded);

        public abstract Builder level(String level);

        public abstract Builder version(String version);

        public abstract Builder loadedAt(DateTime loadedAt);

        public abstract Builder definitionCount(int definitionCount);

        public abstract Builder enabledCount(int enabledCount);

        public abstract Builder unusableDefinitions(int unusableDefinitions);

        public abstract Builder unsupportedDefinitions(int unsupportedDefinitions);

        public abstract Builder total(long total);

        public abstract Builder definitions(List<ConnectMonitorDefinitionResponse> definitions);

        public abstract ConnectMonitorDefinitionsResponse build();
    }

}
