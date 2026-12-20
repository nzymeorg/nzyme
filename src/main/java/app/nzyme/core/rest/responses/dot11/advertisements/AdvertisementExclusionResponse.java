package app.nzyme.core.rest.responses.dot11.advertisements;

import app.nzyme.core.rest.responses.dot11.Dot11MacLinkMetadataResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import java.util.UUID;
import org.joda.time.DateTime;

@AutoValue
public abstract class AdvertisementExclusionResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("name")
    public abstract String name();

    @Nullable
    @JsonProperty("description")
    public abstract String description();

    @JsonProperty("enabled")
    public abstract boolean enabled();

    @JsonProperty("applies_to")
    public abstract String appliesTo();

    @Nullable
    @JsonProperty("bssid")
    public abstract Dot11MacLinkMetadataResponse bssid();

    @Nullable
    @JsonProperty("fingerprint")
    public abstract String fingerprint();

    @Nullable
    @JsonProperty("match_count")
    public abstract Long matchCount();

    @Nullable
    @JsonProperty("last_matched_at")
    public abstract DateTime lastMatchedAt();

    @JsonProperty("matching_anomalies")
    public abstract long matchingAnomalies();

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

    public static AdvertisementExclusionResponse create(UUID uuid, String name, @Nullable String description, boolean enabled, String appliesTo, @Nullable Dot11MacLinkMetadataResponse bssid, @Nullable String fingerprint, @Nullable Long matchCount, @Nullable DateTime lastMatchedAt, long matchingAnomalies, @Nullable String createdByName, @Nullable String createdByEmail, DateTime createdAt, DateTime updatedAt) {
        return builder()
                .uuid(uuid)
                .name(name)
                .description(description)
                .enabled(enabled)
                .appliesTo(appliesTo)
                .bssid(bssid)
                .fingerprint(fingerprint)
                .matchCount(matchCount)
                .lastMatchedAt(lastMatchedAt)
                .matchingAnomalies(matchingAnomalies)
                .createdByName(createdByName)
                .createdByEmail(createdByEmail)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AdvertisementExclusionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder name(String name);

        public abstract Builder description(@Nullable String description);

        public abstract Builder enabled(boolean enabled);

        public abstract Builder appliesTo(String appliesTo);

        public abstract Builder bssid(@Nullable Dot11MacLinkMetadataResponse bssid);

        public abstract Builder fingerprint(@Nullable String fingerprint);

        public abstract Builder matchCount(@Nullable Long matchCount);

        public abstract Builder lastMatchedAt(@Nullable DateTime lastMatchedAt);

        public abstract Builder matchingAnomalies(long matchingAnomalies);

        public abstract Builder createdByName(@Nullable String createdByName);

        public abstract Builder createdByEmail(@Nullable String createdByEmail);

        public abstract Builder createdAt(DateTime createdAt);

        public abstract Builder updatedAt(DateTime updatedAt);

        public abstract AdvertisementExclusionResponse build();
    }

}
