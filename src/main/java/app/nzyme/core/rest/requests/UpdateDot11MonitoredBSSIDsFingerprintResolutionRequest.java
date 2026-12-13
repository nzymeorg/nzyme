package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

@Schema(description = "Body for setting the fingerprint resolution of BSSIDs of a monitored WiFi network.")
@AutoValue
public abstract class UpdateDot11MonitoredBSSIDsFingerprintResolutionRequest {

    @NotNull
    public abstract List<UUID> bssids();

    @NotEmpty
    public abstract String resolution();

    @JsonCreator
    public static UpdateDot11MonitoredBSSIDsFingerprintResolutionRequest create(@Schema(description = "UUIDs of the monitored BSSIDs to change. At most 10,000.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                                                @JsonProperty("bssids") @NotNull List<UUID> bssids,
                                                                                @Schema(description = "Resolution at which recorded fingerprints of these BSSIDs are compared to the expected ones.", allowableValues = {"HIGH", "MEDIUM", "LOW"}, requiredMode = Schema.RequiredMode.REQUIRED)
                                                                                @JsonProperty("resolution") @NotEmpty String resolution) {
        return builder()
                .bssids(bssids)
                .resolution(resolution)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_UpdateDot11MonitoredBSSIDsFingerprintResolutionRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder bssids(@NotNull List<UUID> bssids);

        public abstract Builder resolution(@NotEmpty String resolution);

        public abstract UpdateDot11MonitoredBSSIDsFingerprintResolutionRequest build();
    }
}
