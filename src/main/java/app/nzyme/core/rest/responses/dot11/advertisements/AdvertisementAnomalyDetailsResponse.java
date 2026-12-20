package app.nzyme.core.rest.responses.dot11.advertisements;

import app.nzyme.core.rest.responses.dot11.Dot11MacLinkMetadataResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import java.util.List;
import java.util.UUID;
import org.joda.time.DateTime;

@AutoValue
public abstract class AdvertisementAnomalyDetailsResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("tap_uuid")
    public abstract UUID tapUuid();

    @Nullable
    @JsonProperty("tap_name")
    public abstract String tapName();

    @JsonProperty("anomaly_type")
    public abstract String anomalyType();

    @JsonProperty("anomaly_title")
    public abstract String anomalyTitle();

    @Nullable
    @JsonProperty("bssid")
    public abstract Dot11MacLinkMetadataResponse bssid();

    @JsonProperty("first_seen")
    public abstract DateTime firstSeen();

    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    @JsonProperty("is_active")
    public abstract boolean isActive();

    @JsonProperty("ssid_count")
    public abstract int ssidCount();

    @JsonProperty("requested_ssid_count")
    public abstract int requestedSsidCount();

    @JsonProperty("peak")
    public abstract int peak();

    @JsonProperty("threshold")
    public abstract int threshold();

    @JsonProperty("beacon_frames")
    public abstract long beaconFrames();

    @JsonProperty("proberesp_frames")
    public abstract long proberespFrames();

    @JsonProperty("dropped_ssid_frames")
    public abstract long droppedSsidFrames();

    @JsonProperty("client_count")
    public abstract int clientCount();

    @JsonProperty("sample_ssids")
    public abstract List<String> sampleSsids();

    @JsonProperty("ssid_limit")
    public abstract int ssidLimit();

    @JsonProperty("client_limit")
    public abstract int clientLimit();

    @Nullable
    @JsonProperty("bssid_count")
    public abstract Integer bssidCount();

    @Nullable
    @JsonProperty("fingerprint_count")
    public abstract Integer fingerprintCount();

    @Nullable
    @JsonProperty("detection_rule")
    public abstract String detectionRule();

    @JsonProperty("bssid_limit")
    public abstract int bssidLimit();

    @Nullable
    @JsonProperty("peak_limit")
    public abstract Integer peakLimit();

    @Nullable
    @JsonProperty("exclusion")
    public abstract AdvertisementExclusionReferenceResponse exclusion();

    @Nullable
    @JsonProperty("fingerprints")
    public abstract List<AdvertisementAnomalyFingerprintResponse> fingerprints();

    public static AdvertisementAnomalyDetailsResponse create(UUID uuid, UUID tapUuid, @Nullable String tapName, String anomalyType, String anomalyTitle, @Nullable Dot11MacLinkMetadataResponse bssid, DateTime firstSeen, DateTime lastSeen, boolean isActive, int ssidCount, int requestedSsidCount, int peak, int threshold, long beaconFrames, long proberespFrames, long droppedSsidFrames, int clientCount, List<String> sampleSsids, int ssidLimit, int clientLimit, @Nullable Integer bssidCount, @Nullable Integer fingerprintCount, @Nullable String detectionRule, int bssidLimit, @Nullable Integer peakLimit, @Nullable AdvertisementExclusionReferenceResponse exclusion, @Nullable List<AdvertisementAnomalyFingerprintResponse> fingerprints) {
        return builder()
                .uuid(uuid)
                .tapUuid(tapUuid)
                .tapName(tapName)
                .anomalyType(anomalyType)
                .anomalyTitle(anomalyTitle)
                .bssid(bssid)
                .firstSeen(firstSeen)
                .lastSeen(lastSeen)
                .isActive(isActive)
                .ssidCount(ssidCount)
                .requestedSsidCount(requestedSsidCount)
                .peak(peak)
                .threshold(threshold)
                .beaconFrames(beaconFrames)
                .proberespFrames(proberespFrames)
                .droppedSsidFrames(droppedSsidFrames)
                .clientCount(clientCount)
                .sampleSsids(sampleSsids)
                .ssidLimit(ssidLimit)
                .clientLimit(clientLimit)
                .bssidCount(bssidCount)
                .fingerprintCount(fingerprintCount)
                .detectionRule(detectionRule)
                .bssidLimit(bssidLimit)
                .peakLimit(peakLimit)
                .exclusion(exclusion)
                .fingerprints(fingerprints)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementAnomalyDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder tapUuid(UUID tapUuid);

        public abstract Builder tapName(@Nullable String tapName);

        public abstract Builder anomalyType(String anomalyType);

        public abstract Builder anomalyTitle(String anomalyTitle);

        public abstract Builder bssid(@Nullable Dot11MacLinkMetadataResponse bssid);

        public abstract Builder firstSeen(DateTime firstSeen);

        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract Builder isActive(boolean isActive);

        public abstract Builder ssidCount(int ssidCount);

        public abstract Builder requestedSsidCount(int requestedSsidCount);

        public abstract Builder peak(int peak);

        public abstract Builder threshold(int threshold);

        public abstract Builder beaconFrames(long beaconFrames);

        public abstract Builder proberespFrames(long proberespFrames);

        public abstract Builder droppedSsidFrames(long droppedSsidFrames);

        public abstract Builder clientCount(int clientCount);

        public abstract Builder sampleSsids(List<String> sampleSsids);

        public abstract Builder ssidLimit(int ssidLimit);

        public abstract Builder clientLimit(int clientLimit);

        public abstract Builder bssidCount(@Nullable Integer bssidCount);

        public abstract Builder fingerprintCount(@Nullable Integer fingerprintCount);

        public abstract Builder detectionRule(@Nullable String detectionRule);

        public abstract Builder bssidLimit(int bssidLimit);

        public abstract Builder peakLimit(@Nullable Integer peakLimit);

        public abstract Builder exclusion(@Nullable AdvertisementExclusionReferenceResponse exclusion);

        public abstract Builder fingerprints(@Nullable List<AdvertisementAnomalyFingerprintResponse> fingerprints);

        public abstract AdvertisementAnomalyDetailsResponse build();
    }

}
