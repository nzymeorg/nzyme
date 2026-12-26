package app.nzyme.core.rest.responses.dot11.bandits;

import app.nzyme.core.rest.responses.dot11.Dot11MacLinkMetadataResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.UUID;
import org.joda.time.DateTime;

@AutoValue
public abstract class BanditExclusionResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("name")
    public abstract String name();

    @Nullable
    @JsonProperty("description")
    public abstract String description();

    @JsonProperty("enabled")
    public abstract boolean enabled();

    @Nullable
    @JsonProperty("bandit_source")
    public abstract String banditSource();

    @Nullable
    @JsonProperty("bandit_source_title")
    public abstract String banditSourceTitle();

    @Nullable
    @JsonProperty("bandit_id")
    public abstract String banditId();

    @Nullable
    @JsonProperty("bandit_name")
    public abstract String banditName();

    @Nullable
    @JsonProperty("bssid")
    public abstract Dot11MacLinkMetadataResponse bssid();

    @Nullable
    @JsonProperty("ssid")
    public abstract String ssid();

    @Nullable
    @JsonProperty("fingerprint")
    public abstract String fingerprint();

    @Nullable
    @JsonProperty("device_id")
    public abstract String deviceId();

    @Nullable
    @JsonProperty("match_count")
    public abstract Long matchCount();

    @Nullable
    @JsonProperty("last_matched_at")
    public abstract DateTime lastMatchedAt();

    @Nullable
    @JsonProperty("created_by_name")
    public abstract String createdByName();

    @Nullable
    @JsonProperty("created_by_email")
    public abstract String createdByEmail();

    @JsonProperty("created_at")
    public abstract DateTime createdAt();

    @JsonProperty("updated_at")
    public abstract DateTime updatedAt();

    @Schema(description = "The recorded detections that match the exclusion. Only when a single exclusion is "
            + "requested. Null when they could not be counted within the time limit.")
    @Nullable
    @JsonProperty("impact")
    public abstract BanditExclusionImpactResponse impact();

    public static BanditExclusionResponse create(UUID uuid,
                                                 String name,
                                                 @Nullable String description,
                                                 boolean enabled,
                                                 @Nullable String banditSource,
                                                 @Nullable String banditSourceTitle,
                                                 @Nullable String banditId,
                                                 @Nullable String banditName,
                                                 @Nullable Dot11MacLinkMetadataResponse bssid,
                                                 @Nullable String ssid,
                                                 @Nullable String fingerprint,
                                                 @Nullable String deviceId,
                                                 @Nullable Long matchCount,
                                                 @Nullable DateTime lastMatchedAt,
                                                 @Nullable String createdByName,
                                                 @Nullable String createdByEmail,
                                                 DateTime createdAt,
                                                 DateTime updatedAt,
                                                 @Nullable BanditExclusionImpactResponse impact) {
        return builder()
                .uuid(uuid)
                .name(name)
                .description(description)
                .enabled(enabled)
                .banditSource(banditSource)
                .banditSourceTitle(banditSourceTitle)
                .banditId(banditId)
                .banditName(banditName)
                .bssid(bssid)
                .ssid(ssid)
                .fingerprint(fingerprint)
                .deviceId(deviceId)
                .matchCount(matchCount)
                .lastMatchedAt(lastMatchedAt)
                .createdByName(createdByName)
                .createdByEmail(createdByEmail)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .impact(impact)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditExclusionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder name(String name);

        public abstract Builder description(@Nullable String description);

        public abstract Builder enabled(boolean enabled);

        public abstract Builder banditSource(@Nullable String banditSource);

        public abstract Builder banditSourceTitle(@Nullable String banditSourceTitle);

        public abstract Builder banditId(@Nullable String banditId);

        public abstract Builder banditName(@Nullable String banditName);

        public abstract Builder bssid(@Nullable Dot11MacLinkMetadataResponse bssid);

        public abstract Builder ssid(@Nullable String ssid);

        public abstract Builder fingerprint(@Nullable String fingerprint);

        public abstract Builder deviceId(@Nullable String deviceId);

        public abstract Builder matchCount(@Nullable Long matchCount);

        public abstract Builder lastMatchedAt(@Nullable DateTime lastMatchedAt);

        public abstract Builder createdByName(@Nullable String createdByName);

        public abstract Builder createdByEmail(@Nullable String createdByEmail);

        public abstract Builder createdAt(DateTime createdAt);

        public abstract Builder updatedAt(DateTime updatedAt);

        public abstract Builder impact(@Nullable BanditExclusionImpactResponse impact);

        public abstract BanditExclusionResponse build();
    }

}
