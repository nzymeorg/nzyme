package app.nzyme.core.rest.responses.dot11.devices;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@AutoValue
public abstract class Dot11DeviceDefinitionResponse {

    @JsonProperty("id")
    public abstract String id();

    @JsonProperty("name")
    public abstract String name();

    @Nullable
    @JsonProperty("description")
    public abstract String description();

    @Nullable
    @Schema(description = "Name of the category. Not given when Nzyme Connect named a category that it does not "
            + "describe.")
    @JsonProperty("category")
    public abstract String category();

    @Schema(description = "If the definition describes a WiFi attack platform. Such a definition is also a bandit "
            + "definition.")
    @JsonProperty("bandit")
    public abstract boolean bandit();

    @Nullable
    @Schema(description = "Level of the definition: free, defend or mission. Only given to super administrators.")
    @JsonProperty("level")
    public abstract String level();

    @JsonProperty("rule_count")
    public abstract int ruleCount();

    public static Dot11DeviceDefinitionResponse create(String id,
                                                       String name,
                                                       @Nullable String description,
                                                       @Nullable String category,
                                                       boolean bandit,
                                                       @Nullable String level,
                                                       int ruleCount) {
        return builder()
                .id(id)
                .name(name)
                .description(description)
                .category(category)
                .bandit(bandit)
                .level(level)
                .ruleCount(ruleCount)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11DeviceDefinitionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(String id);

        public abstract Builder name(String name);

        public abstract Builder description(@Nullable String description);

        public abstract Builder category(@Nullable String category);

        public abstract Builder bandit(boolean bandit);

        public abstract Builder level(@Nullable String level);

        public abstract Builder ruleCount(int ruleCount);

        public abstract Dot11DeviceDefinitionResponse build();
    }

}
