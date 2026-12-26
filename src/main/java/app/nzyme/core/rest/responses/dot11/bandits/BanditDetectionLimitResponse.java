package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.UUID;

@AutoValue
public abstract class BanditDetectionLimitResponse {

    @JsonProperty("tap_uuid")
    public abstract UUID tapUuid();

    @Nullable
    @JsonProperty("tap_name")
    public abstract String tapName();

    @Schema(description = "CONNECT or CUSTOM.")
    @JsonProperty("bandit_source")
    public abstract String banditSource();

    @JsonProperty("bandit_id")
    public abstract String banditId();

    @JsonProperty("bandit_name")
    public abstract String banditName();

    @Schema(description = "Number of detections of one bandit that a tap holds at most.")
    @JsonProperty("limit")
    public abstract int limit();

    public static BanditDetectionLimitResponse create(UUID tapUuid,
                                                      @Nullable String tapName,
                                                      String banditSource,
                                                      String banditId,
                                                      String banditName,
                                                      int limit) {
        return new AutoValue_BanditDetectionLimitResponse(tapUuid, tapName, banditSource, banditId, banditName, limit);
    }

}
