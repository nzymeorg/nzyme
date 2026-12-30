package app.nzyme.core.rest.requests;

import app.nzyme.core.dot11.bandits.BanditRule;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;

@Schema(description = "Body for updating a custom bandit. Replaces name, description and all rules.")
@AutoValue
public abstract class UpdateCustomBanditRequest {

    @Nullable
    public abstract String name();

    @Nullable
    public abstract String description();

    @Nullable
    public abstract List<BanditRule> rules();

    @JsonCreator
    public static UpdateCustomBanditRequest create(@Schema(description = "Name of the bandit, at most 128 characters.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                   @JsonProperty("name") String name,
                                                   @Schema(description = "Optional description of the bandit, at most 2,000 characters.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                                   @JsonProperty("description") String description,
                                                   @Schema(description = "The rules, at most 128. The bandit matches when any of its rules matches. A rule has an id, an optional description and up to 8 conditions, which all have to match. A condition names an observable, a match type, up to 256 values of which any may match, and whether it is negated.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                   @JsonProperty("rules") List<BanditRule> rules) {
        return builder()
                .name(name)
                .description(description)
                .rules(rules)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_UpdateCustomBanditRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder name(String name);

        public abstract Builder description(String description);

        public abstract Builder rules(List<BanditRule> rules);

        public abstract UpdateCustomBanditRequest build();
    }

}
