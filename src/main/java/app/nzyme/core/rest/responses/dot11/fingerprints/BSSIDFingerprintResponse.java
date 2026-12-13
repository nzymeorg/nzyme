package app.nzyme.core.rest.responses.dot11.fingerprints;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;
import java.util.List;

@AutoValue
public abstract class BSSIDFingerprintResponse {

    @JsonProperty("fingerprint")
    public abstract String fingerprint();

    @Schema(description = "First report in the time range that held the fingerprint.")
    @JsonProperty("first_seen")
    public abstract DateTime firstSeen();

    @Schema(description = "Last report in the time range that held the fingerprint.")
    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    @Schema(description = "Number of tap reports in the time range that held the fingerprint.")
    @JsonProperty("reports")
    public abstract long reports();

    @Schema(description = "True if beacons had this fingerprint. Taps that do not report the frame types of a fingerprint only show it in reports whose frames all had the same fingerprint.")
    @JsonProperty("in_beacons")
    public abstract boolean inBeacons();

    @Schema(description = "True if probe responses had this fingerprint. Taps that do not report the frame types of a fingerprint only show it in reports whose frames all had the same fingerprint.")
    @JsonProperty("in_probe_responses")
    public abstract boolean inProbeResponses();

    @Schema(description = "False if none of the selected taps reported the parameters of this fingerprint.")
    @JsonProperty("parameters_known")
    public abstract boolean parametersKnown();

    @Schema(description = "Parameters that differ from the most common fingerprint of the BSSID, the first of the list. Null if the parameters of one of the two are not known.")
    @JsonProperty("differences")
    @Nullable
    public abstract List<FingerprintParameterReferenceResponse> differences();

    @Schema(description = "Resolutions at which this is the same fingerprint as the most common one. Null if the parameters of one of the two are not known.")
    @JsonProperty("matching_resolutions")
    @Nullable
    public abstract List<String> matchingResolutions();

    public static BSSIDFingerprintResponse create(String fingerprint, DateTime firstSeen, DateTime lastSeen, long reports, boolean inBeacons, boolean inProbeResponses, boolean parametersKnown, @Nullable List<FingerprintParameterReferenceResponse> differences, @Nullable List<String> matchingResolutions) {
        return builder()
                .fingerprint(fingerprint)
                .firstSeen(firstSeen)
                .lastSeen(lastSeen)
                .reports(reports)
                .inBeacons(inBeacons)
                .inProbeResponses(inProbeResponses)
                .parametersKnown(parametersKnown)
                .differences(differences)
                .matchingResolutions(matchingResolutions)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BSSIDFingerprintResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder fingerprint(String fingerprint);

        public abstract Builder firstSeen(DateTime firstSeen);

        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract Builder reports(long reports);

        public abstract Builder inBeacons(boolean inBeacons);

        public abstract Builder inProbeResponses(boolean inProbeResponses);

        public abstract Builder parametersKnown(boolean parametersKnown);

        public abstract Builder differences(@Nullable List<FingerprintParameterReferenceResponse> differences);

        public abstract Builder matchingResolutions(@Nullable List<String> matchingResolutions);

        public abstract BSSIDFingerprintResponse build();
    }

}
