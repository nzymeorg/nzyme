package app.nzyme.core.rest.responses.dot11.monitoring;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.UUID;

@AutoValue
public abstract class MonitoredFingerprintResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @Schema(description = "The fingerprint at the high resolution.")
    @JsonProperty("fingerprint")
    public abstract String fingerprint();

    @Schema(description = "The fingerprint at the medium resolution. Null if the parameters of the fingerprint are not known.")
    @JsonProperty("fingerprint_medium")
    @Nullable
    public abstract String fingerprintMedium();

    @Schema(description = "The fingerprint at the low resolution. Null if the parameters of the fingerprint are not known.")
    @JsonProperty("fingerprint_low")
    @Nullable
    public abstract String fingerprintLow();

    @Schema(description = "True if the fingerprint is expected in beacons.")
    @JsonProperty("in_beacons")
    public abstract boolean inBeacons();

    @Schema(description = "True if the fingerprint is expected in probe responses.")
    @JsonProperty("in_probe_responses")
    public abstract boolean inProbeResponses();

    @Schema(description = "False if no tap had reported the parameters of the fingerprint when it was added. Such a fingerprint is only compared at the high resolution, whatever the resolution of its BSSID.")
    @JsonProperty("parameters_known")
    public abstract boolean parametersKnown();

    public static MonitoredFingerprintResponse create(UUID uuid, String fingerprint, @Nullable String fingerprintMedium, @Nullable String fingerprintLow, boolean inBeacons, boolean inProbeResponses, boolean parametersKnown) {
        return builder()
                .uuid(uuid)
                .fingerprint(fingerprint)
                .fingerprintMedium(fingerprintMedium)
                .fingerprintLow(fingerprintLow)
                .inBeacons(inBeacons)
                .inProbeResponses(inProbeResponses)
                .parametersKnown(parametersKnown)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_MonitoredFingerprintResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder fingerprint(String fingerprint);

        public abstract Builder fingerprintMedium(@Nullable String fingerprintMedium);

        public abstract Builder fingerprintLow(@Nullable String fingerprintLow);

        public abstract Builder inBeacons(boolean inBeacons);

        public abstract Builder inProbeResponses(boolean inProbeResponses);

        public abstract Builder parametersKnown(boolean parametersKnown);

        public abstract MonitoredFingerprintResponse build();
    }

}
