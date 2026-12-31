package app.nzyme.core.rest.responses.dot11.devices;

import app.nzyme.core.rest.responses.dot11.Dot11MacLinkMetadataResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;
import java.util.UUID;

@AutoValue
public abstract class Dot11DeviceExclusionResponse {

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
    @Schema(description = "ID of the device definition the exclusion is for. Null for an exclusion that is for all device definitions.")
    @JsonProperty("definition_id")
    public abstract String definitionId();

    @Nullable
    @Schema(description = "Name of the device definition, as Nzyme Connect provides it now or, if it no longer does, as it was when the exclusion was saved.")
    @JsonProperty("definition_name")
    public abstract String definitionName();

    @Schema(description = "Whether Nzyme Connect provides the device definition. False for an exclusion without a device definition.")
    @JsonProperty("definition_available")
    public abstract boolean definitionAvailable();

    @Nullable
    @Schema(description = "The BSSID the exclusion is for. Null for an exclusion that is for all BSSIDs.")
    @JsonProperty("bssid")
    public abstract Dot11MacLinkMetadataResponse bssid();

    @Nullable
    @Schema(description = "Number of occasions on which the exclusion kept a BSSID from being recognized, over all taps of the tenant. Reports within 15 minutes of each other count as one occasion. Null for a user who cannot access all taps of the tenant.")
    @JsonProperty("match_count")
    public abstract Long matchCount();

    @Nullable
    @Schema(description = "Null for a user who cannot access all taps of the tenant.")
    @JsonProperty("last_matched_at")
    public abstract DateTime lastMatchedAt();

    @Schema(description = "Number of recorded recognitions that match the exclusion, at the taps the calling user can access.")
    @JsonProperty("matching_recognitions")
    public abstract long matchingRecognitions();

    @Nullable
    @Schema(description = "Null for a user without the dot11_monitoring_manage feature permission.")
    @JsonProperty("created_by_name")
    public abstract String createdByName();

    @Nullable
    @Schema(description = "Null for a user without the dot11_monitoring_manage feature permission.")
    @JsonProperty("created_by_email")
    public abstract String createdByEmail();

    @JsonProperty("created_at")
    public abstract DateTime createdAt();

    @JsonProperty("updated_at")
    public abstract DateTime updatedAt();

    public static Dot11DeviceExclusionResponse create(UUID uuid,
                                                      String name,
                                                      @Nullable String description,
                                                      boolean enabled,
                                                      @Nullable String definitionId,
                                                      @Nullable String definitionName,
                                                      boolean definitionAvailable,
                                                      @Nullable Dot11MacLinkMetadataResponse bssid,
                                                      @Nullable Long matchCount,
                                                      @Nullable DateTime lastMatchedAt,
                                                      long matchingRecognitions,
                                                      @Nullable String createdByName,
                                                      @Nullable String createdByEmail,
                                                      DateTime createdAt,
                                                      DateTime updatedAt) {
        return builder()
                .uuid(uuid)
                .name(name)
                .description(description)
                .enabled(enabled)
                .definitionId(definitionId)
                .definitionName(definitionName)
                .definitionAvailable(definitionAvailable)
                .bssid(bssid)
                .matchCount(matchCount)
                .lastMatchedAt(lastMatchedAt)
                .matchingRecognitions(matchingRecognitions)
                .createdByName(createdByName)
                .createdByEmail(createdByEmail)
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11DeviceExclusionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder name(String name);

        public abstract Builder description(@Nullable String description);

        public abstract Builder enabled(boolean enabled);

        public abstract Builder definitionId(@Nullable String definitionId);

        public abstract Builder definitionName(@Nullable String definitionName);

        public abstract Builder definitionAvailable(boolean definitionAvailable);

        public abstract Builder bssid(@Nullable Dot11MacLinkMetadataResponse bssid);

        public abstract Builder matchCount(@Nullable Long matchCount);

        public abstract Builder lastMatchedAt(@Nullable DateTime lastMatchedAt);

        public abstract Builder matchingRecognitions(long matchingRecognitions);

        public abstract Builder createdByName(@Nullable String createdByName);

        public abstract Builder createdByEmail(@Nullable String createdByEmail);

        public abstract Builder createdAt(DateTime createdAt);

        public abstract Builder updatedAt(DateTime updatedAt);

        public abstract Dot11DeviceExclusionResponse build();
    }

}
