package app.nzyme.core.rest.responses.dot11.devices;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

@AutoValue
public abstract class Dot11DeviceRecognitionsDeletedResponse {

    @JsonProperty("deleted")
    public abstract int deleted();

    public static Dot11DeviceRecognitionsDeletedResponse create(int deleted) {
        return builder()
                .deleted(deleted)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11DeviceRecognitionsDeletedResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder deleted(int deleted);

        public abstract Dot11DeviceRecognitionsDeletedResponse build();
    }

}
