package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import jakarta.validation.constraints.NotEmpty;

@Schema(description = "Body for adding an expected fingerprint to a BSSID of a monitored WiFi network.")
@AutoValue
public abstract class CreateDot11MonitoredBSSIDFingerprintRequest {

    @NotEmpty
    public abstract String fingerprint();

    @Nullable
    public abstract Boolean inBeacons();

    @Nullable
    public abstract Boolean inProbeResponses();

    @JsonCreator
    public static CreateDot11MonitoredBSSIDFingerprintRequest create(@Schema(description = "Expected WiFi fingerprint of the access point, at the high resolution.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                                     @JsonProperty("fingerprint") @NotEmpty String fingerprint,
                                                                     @Schema(description = "Whether the fingerprint is expected in beacons. Defaults to true.")
                                                                     @JsonProperty("in_beacons") @Nullable Boolean inBeacons,
                                                                     @Schema(description = "Whether the fingerprint is expected in probe responses. Defaults to true.")
                                                                     @JsonProperty("in_probe_responses") @Nullable Boolean inProbeResponses) {
        return builder()
                .fingerprint(fingerprint)
                .inBeacons(inBeacons)
                .inProbeResponses(inProbeResponses)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_CreateDot11MonitoredBSSIDFingerprintRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder fingerprint(@NotEmpty String fingerprint);

        public abstract Builder inBeacons(@Nullable Boolean inBeacons);

        public abstract Builder inProbeResponses(@Nullable Boolean inProbeResponses);

        public abstract CreateDot11MonitoredBSSIDFingerprintRequest build();
    }
}
