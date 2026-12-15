package app.nzyme.core.assets.recognition.db;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.annotation.Nullable;

public record RecognitionEvidenceEntry(@JsonProperty("indicator") String indicator,
                                       @JsonProperty("observable") String observable,
                                       @JsonProperty("value") String value,
                                       @JsonProperty("weight") int weight,
                                       @JsonProperty("last_seen") @Nullable String lastSeen,
                                       @JsonProperty("description") @Nullable String description) { }
