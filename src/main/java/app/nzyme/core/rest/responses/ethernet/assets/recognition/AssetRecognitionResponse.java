package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import java.util.List;
import java.util.UUID;
import org.joda.time.DateTime;

@AutoValue
public abstract class AssetRecognitionResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("definition")
    public abstract DeviceReferenceResponse definition();

    @JsonProperty("category")
    public abstract DeviceReferenceResponse category();

    @Nullable
    @JsonProperty("vendor")
    public abstract String vendor();

    @JsonProperty("ancestors")
    public abstract List<DeviceReferenceResponse> ancestors();

    @JsonProperty("vampire")
    public abstract boolean vampire();

    @JsonProperty("conflicting")
    public abstract boolean conflicting();

    @JsonProperty("score")
    public abstract int score();

    @JsonProperty("threshold")
    public abstract int threshold();

    @JsonProperty("evidence")
    public abstract List<AssetRecognitionEvidenceResponse> evidence();

    @JsonProperty("first_recognized_at")
    public abstract DateTime firstRecognizedAt();

    @JsonProperty("last_confirmed_at")
    public abstract DateTime lastConfirmedAt();

    @Nullable
    @JsonProperty("ended_at")
    public abstract DateTime endedAt();

    @Nullable
    @JsonProperty("end_reason")
    public abstract String endReason();

    public static AssetRecognitionResponse create(UUID uuid, DeviceReferenceResponse definition, DeviceReferenceResponse category, String vendor, List<DeviceReferenceResponse> ancestors, boolean vampire, boolean conflicting, int score, int threshold, List<AssetRecognitionEvidenceResponse> evidence, DateTime firstRecognizedAt, DateTime lastConfirmedAt, DateTime endedAt, String endReason) {
        return builder()
                .uuid(uuid)
                .definition(definition)
                .category(category)
                .vendor(vendor)
                .ancestors(ancestors)
                .vampire(vampire)
                .conflicting(conflicting)
                .score(score)
                .threshold(threshold)
                .evidence(evidence)
                .firstRecognizedAt(firstRecognizedAt)
                .lastConfirmedAt(lastConfirmedAt)
                .endedAt(endedAt)
                .endReason(endReason)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AssetRecognitionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);
        public abstract Builder definition(DeviceReferenceResponse definition);
        public abstract Builder category(DeviceReferenceResponse category);
        public abstract Builder vendor(String vendor);
        public abstract Builder ancestors(List<DeviceReferenceResponse> ancestors);
        public abstract Builder vampire(boolean vampire);
        public abstract Builder conflicting(boolean conflicting);
        public abstract Builder score(int score);
        public abstract Builder threshold(int threshold);
        public abstract Builder evidence(List<AssetRecognitionEvidenceResponse> evidence);
        public abstract Builder firstRecognizedAt(DateTime firstRecognizedAt);
        public abstract Builder lastConfirmedAt(DateTime lastConfirmedAt);
        public abstract Builder endedAt(DateTime endedAt);
        public abstract Builder endReason(String endReason);
        public abstract AssetRecognitionResponse build();
    }

}
