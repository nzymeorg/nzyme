package app.nzyme.core.rest.responses.dot11.bandits;

import app.nzyme.core.rest.responses.dot11.Dot11MacLinkMetadataResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;
import java.util.UUID;
import org.joda.time.DateTime;

@AutoValue
public abstract class BanditDetectionResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("bandit_source")
    public abstract String banditSource();

    @JsonProperty("bandit_source_title")
    public abstract String banditSourceTitle();

    @JsonProperty("bandit_id")
    public abstract String banditId();

    @JsonProperty("bandit_name")
    public abstract String banditName();

    @JsonProperty("bssid")
    public abstract Dot11MacLinkMetadataResponse bssid();

    @Nullable
    @JsonProperty("device_id")
    public abstract String deviceId();

    @Nullable
    @JsonProperty("device_name")
    public abstract String deviceName();

    @JsonProperty("rule_id")
    public abstract String ruleId();

    @JsonProperty("ssids")
    public abstract List<String> ssids();

    @JsonProperty("first_seen")
    public abstract DateTime firstSeen();

    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    @Schema(description = "If the selected taps recorded the detection in the previous 5 minutes, no enabled "
            + "exclusion leaves it out, the definition of its bandit still exists, its bandit is not disabled "
            + "and its bandit is detected by the settings of the tenant.")
    @JsonProperty("is_active")
    public abstract boolean isActive();

    @Schema(description = "If an enabled exclusion matches the detection, by the rule of excluded_by.")
    @JsonProperty("is_excluded")
    public abstract boolean isExcluded();

    @Schema(description = "If the definition of the bandit still exists. A bandit without a definition is no "
            + "longer detected.")
    @JsonProperty("definition_exists")
    public abstract boolean definitionExists();

    @Schema(description = "If the settings of the tenant have bandits of this source detected. False when "
            + "bandit detection is switched off, and for a bandit from Nzyme Connect when bandits from Nzyme "
            + "Connect are not detected.")
    @JsonProperty("detection_enabled")
    public abstract boolean detectionEnabled();

    @Schema(description = "If the bandit is enabled for the tenant. A disabled bandit records no new "
            + "detections.")
    @JsonProperty("bandit_enabled")
    public abstract boolean banditEnabled();

    @Schema(description = "The enabled exclusions that match the detection. An exclusion matches when the "
            + "detection has its bandit, BSSID and device ID, a tap the calling user can access recorded its SSID "
            + "and its fingerprint for the detection, and no such tap has seen the detection since the exclusion "
            + "applied. These are the detections that the exclusion counts and that applying it deletes.")
    @JsonProperty("excluded_by")
    public abstract List<BanditDetectionExclusionResponse> excludedBy();

    @JsonProperty("tap_count")
    public abstract int tapCount();

    @Nullable
    @JsonProperty("signal_strength")
    public abstract Integer signalStrength();

    @Schema(description = "Number of senders that the selected taps recorded at the BSSID in the 15 minutes "
            + "before the detection was last seen. Senders are the devices that send from a BSSID, told apart by "
            + "the clocks in their frames. Only in the list of detections. Null for a detection of a device that "
            + "names itself, and when the senders could not be counted within the time limit.")
    @Nullable
    @JsonProperty("sender_count")
    public abstract Integer senderCount();

    public static BanditDetectionResponse create(UUID uuid,
                                                 String banditSource,
                                                 String banditSourceTitle,
                                                 String banditId,
                                                 String banditName,
                                                 Dot11MacLinkMetadataResponse bssid,
                                                 @Nullable String deviceId,
                                                 @Nullable String deviceName,
                                                 String ruleId,
                                                 List<String> ssids,
                                                 DateTime firstSeen,
                                                 DateTime lastSeen,
                                                 boolean isActive,
                                                 boolean definitionExists,
                                                 boolean detectionEnabled,
                                                 boolean banditEnabled,
                                                 List<BanditDetectionExclusionResponse> excludedBy,
                                                 int tapCount,
                                                 @Nullable Integer signalStrength,
                                                 @Nullable Integer senderCount) {
        return builder()
                .uuid(uuid)
                .banditSource(banditSource)
                .banditSourceTitle(banditSourceTitle)
                .banditId(banditId)
                .banditName(banditName)
                .bssid(bssid)
                .deviceId(deviceId)
                .deviceName(deviceName)
                .ruleId(ruleId)
                .ssids(ssids)
                .firstSeen(firstSeen)
                .lastSeen(lastSeen)
                .isActive(isActive)
                .isExcluded(!excludedBy.isEmpty())
                .definitionExists(definitionExists)
                .detectionEnabled(detectionEnabled)
                .banditEnabled(banditEnabled)
                .excludedBy(excludedBy)
                .tapCount(tapCount)
                .signalStrength(signalStrength)
                .senderCount(senderCount)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditDetectionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder banditSource(String banditSource);

        public abstract Builder banditSourceTitle(String banditSourceTitle);

        public abstract Builder banditId(String banditId);

        public abstract Builder banditName(String banditName);

        public abstract Builder bssid(Dot11MacLinkMetadataResponse bssid);

        public abstract Builder deviceId(@Nullable String deviceId);

        public abstract Builder deviceName(@Nullable String deviceName);

        public abstract Builder ruleId(String ruleId);

        public abstract Builder ssids(List<String> ssids);

        public abstract Builder firstSeen(DateTime firstSeen);

        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract Builder isActive(boolean isActive);

        public abstract Builder isExcluded(boolean isExcluded);

        public abstract Builder excludedBy(List<BanditDetectionExclusionResponse> excludedBy);

        public abstract Builder definitionExists(boolean definitionExists);

        public abstract Builder detectionEnabled(boolean detectionEnabled);

        public abstract Builder banditEnabled(boolean banditEnabled);

        public abstract Builder tapCount(int tapCount);

        public abstract Builder signalStrength(@Nullable Integer signalStrength);

        public abstract Builder senderCount(@Nullable Integer senderCount);

        public abstract BanditDetectionResponse build();
    }

}
