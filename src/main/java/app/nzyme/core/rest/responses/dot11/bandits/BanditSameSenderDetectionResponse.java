package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import org.joda.time.DateTime;

import java.util.UUID;

@AutoValue
public abstract class BanditSameSenderDetectionResponse {

    @Schema(description = "ID of the sender of this detection that was also recorded at the other BSSID, as it is "
            + "listed with the senders.")
    @JsonProperty("sender_id")
    public abstract String senderId();

    @JsonProperty("detection_uuid")
    public abstract UUID detectionUuid();

    @JsonProperty("bandit_name")
    public abstract String banditName();

    @JsonProperty("bssid")
    public abstract String bssid();

    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    public static BanditSameSenderDetectionResponse create(String senderId,
                                                           UUID detectionUuid,
                                                           String banditName,
                                                           String bssid,
                                                           DateTime lastSeen) {
        return new AutoValue_BanditSameSenderDetectionResponse(senderId, detectionUuid, banditName, bssid,
                lastSeen);
    }

}
