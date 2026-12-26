package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

@AutoValue
public abstract class BanditDetectionsDeletedResponse {

    @JsonProperty("deleted")
    public abstract int deleted();

    public static BanditDetectionsDeletedResponse create(int deleted) {
        return builder()
                .deleted(deleted)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditDetectionsDeletedResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder deleted(int deleted);

        public abstract BanditDetectionsDeletedResponse build();
    }

}
