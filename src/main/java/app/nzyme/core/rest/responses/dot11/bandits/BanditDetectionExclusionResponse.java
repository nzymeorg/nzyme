package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import java.util.UUID;

@AutoValue
public abstract class BanditDetectionExclusionResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("name")
    public abstract String name();

    public static BanditDetectionExclusionResponse create(UUID uuid, String name) {
        return new AutoValue_BanditDetectionExclusionResponse(uuid, name);
    }

}
