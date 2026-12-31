package app.nzyme.core.rest.responses.ethernet.assets.recognition;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "A device definition that an asset is recognized as.")
@AutoValue
public abstract class AssetRecognitionReferenceResponse {

    @JsonProperty("definition_id")
    public abstract String definitionId();

    @JsonProperty("name")
    public abstract String name();

    @JsonProperty("category_id")
    public abstract String categoryId();

    @JsonProperty("category_name")
    public abstract String categoryName();

    @JsonProperty("vampire")
    public abstract boolean vampire();

    @JsonProperty("conflicting")
    public abstract boolean conflicting();

    public static AssetRecognitionReferenceResponse create(String definitionId, String name, String categoryId, String categoryName, boolean vampire, boolean conflicting) {
        return builder()
                .definitionId(definitionId)
                .name(name)
                .categoryId(categoryId)
                .categoryName(categoryName)
                .vampire(vampire)
                .conflicting(conflicting)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AssetRecognitionReferenceResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder definitionId(String definitionId);
        public abstract Builder name(String name);
        public abstract Builder categoryId(String categoryId);
        public abstract Builder categoryName(String categoryName);
        public abstract Builder vampire(boolean vampire);
        public abstract Builder conflicting(boolean conflicting);
        public abstract AssetRecognitionReferenceResponse build();
    }

}
