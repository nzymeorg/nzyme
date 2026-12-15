package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import java.util.List;
import java.util.UUID;
import org.joda.time.DateTime;

@AutoValue
public abstract class DeviceRecognitionExclusionResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("name")
    public abstract String name();

    @Nullable
    @JsonProperty("description")
    public abstract String description();

    @JsonProperty("enabled")
    public abstract boolean enabled();

    @JsonProperty("effect")
    public abstract String effect();

    @Nullable
    @JsonProperty("mac")
    public abstract String mac();

    @JsonProperty("mac_is_prefix")
    public abstract boolean macIsPrefix();

    @Nullable
    @JsonProperty("address_cidr")
    public abstract String addressCidr();

    @Nullable
    @JsonProperty("segment")
    public abstract DeviceSegmentReferenceResponse segment();

    @JsonProperty("definitions")
    public abstract List<DeviceReferenceResponse> definitions();

    @JsonProperty("categories")
    public abstract List<DeviceReferenceResponse> categories();

    @JsonProperty("match_count")
    public abstract long matchCount();

    @Nullable
    @JsonProperty("last_matched_at")
    public abstract DateTime lastMatchedAt();

    @Nullable
    @JsonProperty("impact")
    public abstract DeviceRecognitionExclusionImpactResponse impact();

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

    public static DeviceRecognitionExclusionResponse create(UUID uuid, String name, String description, boolean enabled, String effect, String mac, boolean macIsPrefix, String addressCidr, DeviceSegmentReferenceResponse segment, List<DeviceReferenceResponse> definitions, List<DeviceReferenceResponse> categories, long matchCount, DateTime lastMatchedAt, DeviceRecognitionExclusionImpactResponse impact, String createdByName, String createdByEmail, DateTime createdAt, DateTime updatedAt) {
        return builder()
                .uuid(uuid)
                .name(name)
                .description(description)
                .enabled(enabled)
                .effect(effect)
                .mac(mac)
                .macIsPrefix(macIsPrefix)
                .addressCidr(addressCidr)
                .segment(segment)
                .definitions(definitions)
                .categories(categories)
                .matchCount(matchCount)
                .lastMatchedAt(lastMatchedAt)
                .impact(impact)
                .createdByName(createdByName)
                .createdByEmail(createdByEmail)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DeviceRecognitionExclusionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);
        public abstract Builder name(String name);
        public abstract Builder description(String description);
        public abstract Builder enabled(boolean enabled);
        public abstract Builder effect(String effect);
        public abstract Builder mac(String mac);
        public abstract Builder macIsPrefix(boolean macIsPrefix);
        public abstract Builder addressCidr(String addressCidr);
        public abstract Builder segment(DeviceSegmentReferenceResponse segment);
        public abstract Builder definitions(List<DeviceReferenceResponse> definitions);
        public abstract Builder categories(List<DeviceReferenceResponse> categories);
        public abstract Builder matchCount(long matchCount);
        public abstract Builder lastMatchedAt(DateTime lastMatchedAt);
        public abstract Builder impact(DeviceRecognitionExclusionImpactResponse impact);
        public abstract Builder createdByName(String createdByName);
        public abstract Builder createdByEmail(String createdByEmail);
        public abstract Builder createdAt(DateTime createdAt);
        public abstract Builder updatedAt(DateTime updatedAt);
        public abstract DeviceRecognitionExclusionResponse build();
    }
}
