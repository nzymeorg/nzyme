package app.nzyme.core.rest.responses.dot11.advertisements;

import app.nzyme.core.rest.responses.dot11.Dot11MacLinkMetadataResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import java.util.List;
import java.util.UUID;
import org.joda.time.DateTime;

@AutoValue
public abstract class AdvertisementAnomalySsidDetailsResponse {

    @JsonProperty("ssid")
    public abstract String ssid();

    @JsonProperty("first_seen")
    public abstract DateTime firstSeen();

    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    @JsonProperty("beacon_frames")
    public abstract long beaconFrames();

    @JsonProperty("proberesp_frames")
    public abstract long proberespFrames();

    @JsonProperty("first_advertised")
    public abstract DateTime firstAdvertised();

    @JsonProperty("appeared_with_anomaly")
    public abstract boolean appearedWithAnomaly();

    @Nullable
    @JsonProperty("requested_by")
    public abstract List<Dot11MacLinkMetadataResponse> requestedBy();

    @Nullable
    @JsonProperty("requested_by_count")
    public abstract Integer requestedByCount();

    @Nullable
    @JsonProperty("monitored_network_uuid")
    public abstract UUID monitoredNetworkUuid();

    @JsonProperty("is_monitored")
    public abstract boolean isMonitored();

    @Nullable
    @JsonProperty("is_approved")
    public abstract Boolean isApproved();

    @Nullable
    @JsonProperty("bssids")
    public abstract List<Dot11MacLinkMetadataResponse> bssids();

    @Nullable
    @JsonProperty("bssid_count")
    public abstract Integer bssidCount();

    @Nullable
    @JsonProperty("fingerprint")
    public abstract String fingerprint();

    @Nullable
    @JsonProperty("signal_strength_min")
    public abstract Integer signalStrengthMin();

    @Nullable
    @JsonProperty("signal_strength_max")
    public abstract Integer signalStrengthMax();

    public static AdvertisementAnomalySsidDetailsResponse create(String ssid, DateTime firstSeen, DateTime lastSeen, long beaconFrames, long proberespFrames, DateTime firstAdvertised, boolean appearedWithAnomaly, @Nullable List<Dot11MacLinkMetadataResponse> requestedBy, @Nullable Integer requestedByCount, @Nullable UUID monitoredNetworkUuid, boolean isMonitored, @Nullable Boolean isApproved, @Nullable List<Dot11MacLinkMetadataResponse> bssids, @Nullable Integer bssidCount, @Nullable String fingerprint, @Nullable Integer signalStrengthMin, @Nullable Integer signalStrengthMax) {
        return builder()
                .ssid(ssid)
                .firstSeen(firstSeen)
                .lastSeen(lastSeen)
                .beaconFrames(beaconFrames)
                .proberespFrames(proberespFrames)
                .firstAdvertised(firstAdvertised)
                .appearedWithAnomaly(appearedWithAnomaly)
                .requestedBy(requestedBy)
                .requestedByCount(requestedByCount)
                .monitoredNetworkUuid(monitoredNetworkUuid)
                .isMonitored(isMonitored)
                .isApproved(isApproved)
                .bssids(bssids)
                .bssidCount(bssidCount)
                .fingerprint(fingerprint)
                .signalStrengthMin(signalStrengthMin)
                .signalStrengthMax(signalStrengthMax)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementAnomalySsidDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder ssid(String ssid);

        public abstract Builder firstSeen(DateTime firstSeen);

        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract Builder beaconFrames(long beaconFrames);

        public abstract Builder proberespFrames(long proberespFrames);

        public abstract Builder firstAdvertised(DateTime firstAdvertised);

        public abstract Builder appearedWithAnomaly(boolean appearedWithAnomaly);

        public abstract Builder requestedBy(@Nullable List<Dot11MacLinkMetadataResponse> requestedBy);

        public abstract Builder requestedByCount(@Nullable Integer requestedByCount);

        public abstract Builder monitoredNetworkUuid(@Nullable UUID monitoredNetworkUuid);

        public abstract Builder isMonitored(boolean isMonitored);

        public abstract Builder isApproved(@Nullable Boolean isApproved);

        public abstract Builder bssids(@Nullable List<Dot11MacLinkMetadataResponse> bssids);

        public abstract Builder bssidCount(@Nullable Integer bssidCount);

        public abstract Builder fingerprint(@Nullable String fingerprint);

        public abstract Builder signalStrengthMin(@Nullable Integer signalStrengthMin);

        public abstract Builder signalStrengthMax(@Nullable Integer signalStrengthMax);

        public abstract AdvertisementAnomalySsidDetailsResponse build();
    }

}
