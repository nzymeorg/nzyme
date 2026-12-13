package app.nzyme.core.rest.responses.dot11.monitoring.configimport;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

@AutoValue
public abstract class FingerprintImportDataResponse {

    @JsonProperty("fingerprint")
    public abstract String fingerprint();

    @JsonProperty("exists")
    public abstract boolean exists();

    @Schema(description = "True if beacons of the BSSID had this fingerprint.")
    @JsonProperty("in_beacons")
    public abstract boolean inBeacons();

    @Schema(description = "True if probe responses of the BSSID had this fingerprint.")
    @JsonProperty("in_probe_responses")
    public abstract boolean inProbeResponses();

    @Schema(description = "False if no tap reported the parameters of the fingerprint. It can be imported, but is only compared at the high resolution.")
    @JsonProperty("parameters_known")
    public abstract boolean parametersKnown();

    public static FingerprintImportDataResponse create(String fingerprint, boolean exists, boolean inBeacons, boolean inProbeResponses, boolean parametersKnown) {
        return builder()
                .fingerprint(fingerprint)
                .exists(exists)
                .inBeacons(inBeacons)
                .inProbeResponses(inProbeResponses)
                .parametersKnown(parametersKnown)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_FingerprintImportDataResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder fingerprint(String fingerprint);

        public abstract Builder exists(boolean exists);

        public abstract Builder inBeacons(boolean inBeacons);

        public abstract Builder inProbeResponses(boolean inProbeResponses);

        public abstract Builder parametersKnown(boolean parametersKnown);

        public abstract FingerprintImportDataResponse build();
    }

}
