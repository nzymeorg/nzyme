package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import app.nzyme.core.rest.responses.ethernet.EthernetMacAddressResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.UUID;

@AutoValue
public abstract class RecognizedVampireResponse {

    @JsonProperty("uuid")
    @Schema(description = "UUID of the finding.")
    public abstract UUID uuid();

    @Nullable
    @JsonProperty("asset_uuid")
    @Schema(description = "Missing if the asset is no longer known.")
    public abstract UUID assetUuid();

    @JsonProperty("mac")
    public abstract EthernetMacAddressResponse mac();

    @Nullable
    @JsonProperty("name")
    @Schema(description = "Name of the asset from its context, if it has one.")
    public abstract String name();

    @Nullable
    @JsonProperty("hostname")
    @Schema(description = "Most recently seen hostname of the asset, or the one it had when the finding was last confirmed.")
    public abstract String hostname();

    @JsonProperty("definition")
    public abstract DeviceReferenceResponse definition();

    @JsonProperty("category")
    public abstract DeviceReferenceResponse category();

    @Nullable
    @JsonProperty("vendor")
    public abstract String vendor();

    @JsonProperty("score")
    public abstract int score();

    @JsonProperty("first_recognized_at")
    @Schema(description = "When the asset was recognized as this vampire for the first time.")
    public abstract DateTime firstRecognizedAt();

    @JsonProperty("last_seen")
    @Schema(description = "When the asset was last seen while it was recognized as this vampire.")
    public abstract DateTime lastSeen();

    @Nullable
    @JsonProperty("ended_at")
    @Schema(description = "When the recognition behind the finding ended. Missing while the finding is active.")
    public abstract DateTime endedAt();

    @Nullable
    @JsonProperty("end_reason")
    @Schema(description = "Why the recognition ended.",
            allowableValues = {"EVIDENCE", "DISABLED", "EXCLUDED", "MORE_SPECIFIC", "DEFINITION_REMOVED", "DEFINITIONS_UNAVAILABLE"})
    public abstract String endReason();

    @Nullable
    @JsonProperty("alerting")
    @Schema(description = "What the alerting of the tenant makes of an active finding: ALERTING, OFF (alerting is "
            + "off for the vampire and its category), OUT_OF_SCOPE (alerting is limited to segments the asset is "
            + "not part of) or EXCLUDED (an exclusion covers the asset). Missing for a finding that ended.",
            allowableValues = {"ALERTING", "OFF", "OUT_OF_SCOPE", "EXCLUDED"})
    public abstract String alerting();

    public static RecognizedVampireResponse create(UUID uuid, @Nullable UUID assetUuid, EthernetMacAddressResponse mac,
                                                   @Nullable String name, @Nullable String hostname,
                                                   DeviceReferenceResponse definition,
                                                   DeviceReferenceResponse category, @Nullable String vendor,
                                                   int score, DateTime firstRecognizedAt, DateTime lastSeen,
                                                   @Nullable DateTime endedAt, @Nullable String endReason,
                                                   @Nullable String alerting) {
        return builder()
                .uuid(uuid)
                .assetUuid(assetUuid)
                .mac(mac)
                .name(name)
                .hostname(hostname)
                .definition(definition)
                .category(category)
                .vendor(vendor)
                .score(score)
                .firstRecognizedAt(firstRecognizedAt)
                .lastSeen(lastSeen)
                .endedAt(endedAt)
                .endReason(endReason)
                .alerting(alerting)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_RecognizedVampireResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);
        public abstract Builder assetUuid(UUID assetUuid);
        public abstract Builder mac(EthernetMacAddressResponse mac);
        public abstract Builder name(String name);
        public abstract Builder hostname(String hostname);
        public abstract Builder definition(DeviceReferenceResponse definition);
        public abstract Builder category(DeviceReferenceResponse category);
        public abstract Builder vendor(String vendor);
        public abstract Builder score(int score);
        public abstract Builder firstRecognizedAt(DateTime firstRecognizedAt);
        public abstract Builder lastSeen(DateTime lastSeen);
        public abstract Builder endedAt(DateTime endedAt);
        public abstract Builder endReason(String endReason);
        public abstract Builder alerting(String alerting);
        public abstract RecognizedVampireResponse build();
    }

}
