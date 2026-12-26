package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.joda.time.DateTime;

@AutoValue
public abstract class BanditSightingResponse {

    @JsonProperty("tap_uuid")
    public abstract UUID tapUuid();

    @Nullable
    @JsonProperty("tap_name")
    public abstract String tapName();

    @JsonProperty("rule_id")
    public abstract String ruleId();

    @JsonProperty("evidence")
    public abstract List<BanditEvidenceResponse> evidence();

    @JsonProperty("ssids")
    public abstract List<String> ssids();

    @JsonProperty("fingerprints")
    public abstract List<String> fingerprints();

    @JsonProperty("details")
    public abstract Map<String, String> details();

    @Nullable
    @JsonProperty("signal_strength")
    public abstract Integer signalStrength();

    @JsonProperty("first_seen")
    public abstract DateTime firstSeen();

    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    public static BanditSightingResponse create(UUID tapUuid,
                                                @Nullable String tapName,
                                                String ruleId,
                                                List<BanditEvidenceResponse> evidence,
                                                List<String> ssids,
                                                List<String> fingerprints,
                                                Map<String, String> details,
                                                @Nullable Integer signalStrength,
                                                DateTime firstSeen,
                                                DateTime lastSeen) {
        return builder()
                .tapUuid(tapUuid)
                .tapName(tapName)
                .ruleId(ruleId)
                .evidence(evidence)
                .ssids(ssids)
                .fingerprints(fingerprints)
                .details(details)
                .signalStrength(signalStrength)
                .firstSeen(firstSeen)
                .lastSeen(lastSeen)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditSightingResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder tapUuid(UUID tapUuid);

        public abstract Builder tapName(@Nullable String tapName);

        public abstract Builder ruleId(String ruleId);

        public abstract Builder evidence(List<BanditEvidenceResponse> evidence);

        public abstract Builder ssids(List<String> ssids);

        public abstract Builder fingerprints(List<String> fingerprints);

        public abstract Builder details(Map<String, String> details);

        public abstract Builder signalStrength(@Nullable Integer signalStrength);

        public abstract Builder firstSeen(DateTime firstSeen);

        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract BanditSightingResponse build();
    }

}
