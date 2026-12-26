package app.nzyme.core.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.annotation.Nullable;

import java.util.List;

public record BanditRule(@JsonProperty("id") String id,
                         @JsonProperty("description") @Nullable String description,
                         @JsonProperty("conditions") List<BanditCondition> conditions) { }
