package app.nzyme.core.rest.responses.dot11.devices;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

@Schema(description = "A WiFi device definition that a BSSID was recognized as.")
@AutoValue
public abstract class Dot11RecognizedDeviceSummaryResponse {

    @JsonProperty("id")
    public abstract String id();

    @JsonProperty("name")
    public abstract String name();

    @Nullable
    @JsonProperty("category")
    public abstract String category();

    @JsonProperty("bandit")
    public abstract boolean bandit();

    public static Dot11RecognizedDeviceSummaryResponse create(String id,
                                                              String name,
                                                              @Nullable String category,
                                                              boolean bandit) {
        return builder()
                .id(id)
                .name(name)
                .category(category)
                .bandit(bandit)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11RecognizedDeviceSummaryResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(String id);

        public abstract Builder name(String name);

        public abstract Builder category(@Nullable String category);

        public abstract Builder bandit(boolean bandit);

        public abstract Dot11RecognizedDeviceSummaryResponse build();
    }

}
