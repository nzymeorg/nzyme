package app.nzyme.core.rest.responses.dot11.advertisements;

import app.nzyme.core.rest.responses.dot11.Dot11MacLinkMetadataResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;
import org.joda.time.DateTime;

@AutoValue
public abstract class AdvertisementAnomalyClientDetailsResponse {

    @JsonProperty("client")
    public abstract Dot11MacLinkMetadataResponse client();

    @JsonProperty("answered_frames")
    public abstract long answeredFrames();

    @JsonProperty("answered_ssids")
    public abstract List<String> answeredSsids();

    @JsonProperty("requested_ssids")
    public abstract List<String> requestedSsids();

    @JsonProperty("requested_ssid_count")
    public abstract long requestedSsidCount();

    @JsonProperty("tx_frames")
    public abstract long txFrames();

    @JsonProperty("rx_frames")
    public abstract long rxFrames();

    @JsonProperty("first_seen")
    public abstract DateTime firstSeen();

    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    @JsonProperty("connection_frames")
    public abstract long connectionFrames();

    @JsonProperty("connected_ssids")
    public abstract List<String> connectedSsids();

    public static AdvertisementAnomalyClientDetailsResponse create(Dot11MacLinkMetadataResponse client, long answeredFrames, List<String> answeredSsids, List<String> requestedSsids, long requestedSsidCount, long txFrames, long rxFrames, DateTime firstSeen, DateTime lastSeen, long connectionFrames, List<String> connectedSsids) {
        return builder()
                .client(client)
                .answeredFrames(answeredFrames)
                .answeredSsids(answeredSsids)
                .requestedSsids(requestedSsids)
                .requestedSsidCount(requestedSsidCount)
                .txFrames(txFrames)
                .rxFrames(rxFrames)
                .firstSeen(firstSeen)
                .lastSeen(lastSeen)
                .connectionFrames(connectionFrames)
                .connectedSsids(connectedSsids)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementAnomalyClientDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder client(Dot11MacLinkMetadataResponse client);

        public abstract Builder answeredFrames(long answeredFrames);

        public abstract Builder answeredSsids(List<String> answeredSsids);

        public abstract Builder requestedSsids(List<String> requestedSsids);

        public abstract Builder requestedSsidCount(long requestedSsidCount);

        public abstract Builder txFrames(long txFrames);

        public abstract Builder rxFrames(long rxFrames);

        public abstract Builder firstSeen(DateTime firstSeen);

        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract Builder connectionFrames(long connectionFrames);

        public abstract Builder connectedSsids(List<String> connectedSsids);

        public abstract AdvertisementAnomalyClientDetailsResponse build();
    }

}
