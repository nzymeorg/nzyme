package app.nzyme.core.rest.responses.dot11.bandits;

import app.nzyme.core.dot11.bandits.BanditRule;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;
import org.joda.time.DateTime;

@AutoValue
public abstract class BanditDefinitionResponse {

    @JsonProperty("source")
    public abstract String source();

    @JsonProperty("source_title")
    public abstract String sourceTitle();

    @JsonProperty("id")
    public abstract String id();

    @JsonProperty("name")
    public abstract String name();

    @Nullable
    @JsonProperty("description")
    public abstract String description();

    @Nullable
    @Schema(description = "Name of the category of a definition from Nzyme Connect. Custom bandits have none.")
    @JsonProperty("category")
    public abstract String category();

    @Nullable
    @Schema(description = "Level of a definition from Nzyme Connect: free, defend or mission. Only given to super administrators.")
    @JsonProperty("level")
    public abstract String level();

    @JsonProperty("rules")
    public abstract List<BanditRule> rules();

    @JsonProperty("unusable_rules")
    public abstract int unusableRules();

    @Nullable
    @Schema(description = "If the bandit is detected for the tenant. A disabled bandit records no new "
            + "detections and raises no alerts. Not given for a bandit from Nzyme Connect that was requested "
            + "without a tenant.")
    @JsonProperty("enabled")
    public abstract Boolean enabled();

    @Nullable
    @Schema(description = "When the bandit was disabled for the tenant.")
    @JsonProperty("disabled_at")
    public abstract DateTime disabledAt();

    @Nullable
    @Schema(description = "Name of the user who disabled the bandit.")
    @JsonProperty("disabled_by_name")
    public abstract String disabledByName();

    @Nullable
    @JsonProperty("created_at")
    public abstract DateTime createdAt();

    @Nullable
    @JsonProperty("updated_at")
    public abstract DateTime updatedAt();

    public static BanditDefinitionResponse create(String source,
                                                  String sourceTitle,
                                                  String id,
                                                  String name,
                                                  @Nullable String description,
                                                  @Nullable String category,
                                                  @Nullable String level,
                                                  List<BanditRule> rules,
                                                  int unusableRules,
                                                  @Nullable Boolean enabled,
                                                  @Nullable DateTime disabledAt,
                                                  @Nullable String disabledByName,
                                                  @Nullable DateTime createdAt,
                                                  @Nullable DateTime updatedAt) {
        return builder()
                .source(source)
                .sourceTitle(sourceTitle)
                .id(id)
                .name(name)
                .description(description)
                .category(category)
                .level(level)
                .rules(rules)
                .unusableRules(unusableRules)
                .enabled(enabled)
                .disabledAt(disabledAt)
                .disabledByName(disabledByName)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditDefinitionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder source(String source);

        public abstract Builder sourceTitle(String sourceTitle);

        public abstract Builder id(String id);

        public abstract Builder name(String name);

        public abstract Builder description(@Nullable String description);

        public abstract Builder category(@Nullable String category);

        public abstract Builder level(@Nullable String level);

        public abstract Builder rules(List<BanditRule> rules);

        public abstract Builder unusableRules(int unusableRules);

        public abstract Builder enabled(@Nullable Boolean enabled);

        public abstract Builder disabledAt(@Nullable DateTime disabledAt);

        public abstract Builder disabledByName(@Nullable String disabledByName);

        public abstract Builder createdAt(@Nullable DateTime createdAt);

        public abstract Builder updatedAt(@Nullable DateTime updatedAt);

        public abstract BanditDefinitionResponse build();
    }

}
