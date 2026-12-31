package app.nzyme.core.rest.responses.dot11.devices;

import app.nzyme.core.rest.responses.dot11.bandits.BanditEvidenceResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import java.util.List;
import org.joda.time.DateTime;

@AutoValue
public abstract class Dot11RecognizedDeviceResponse {

    @JsonProperty("definition")
    public abstract Dot11RecognizedDeviceSummaryResponse definition();

    @Schema(description = "The rule that matched in the last report that was recorded.")
    @JsonProperty("rule_id")
    public abstract String ruleId();

    @Nullable
    @Schema(description = "Description of that rule, if the definition still has it.")
    @JsonProperty("rule_description")
    public abstract String ruleDescription();

    @Schema(description = "What the rule matched on, of the selected tap that recognized the device last.")
    @JsonProperty("evidence")
    public abstract List<BanditEvidenceResponse> evidence();

    @Schema(description = "Number of selected taps that recognized the device at the BSSID.")
    @JsonProperty("tap_count")
    public abstract int tapCount();

    @JsonProperty("first_seen")
    public abstract DateTime firstSeen();

    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    public static Dot11RecognizedDeviceResponse create(Dot11RecognizedDeviceSummaryResponse definition,
                                                       String ruleId,
                                                       @Nullable String ruleDescription,
                                                       List<BanditEvidenceResponse> evidence,
                                                       int tapCount,
                                                       DateTime firstSeen,
                                                       DateTime lastSeen) {
        return builder()
                .definition(definition)
                .ruleId(ruleId)
                .ruleDescription(ruleDescription)
                .evidence(evidence)
                .tapCount(tapCount)
                .firstSeen(firstSeen)
                .lastSeen(lastSeen)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11RecognizedDeviceResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder definition(Dot11RecognizedDeviceSummaryResponse definition);

        public abstract Builder ruleId(String ruleId);

        public abstract Builder ruleDescription(@Nullable String ruleDescription);

        public abstract Builder evidence(List<BanditEvidenceResponse> evidence);

        public abstract Builder tapCount(int tapCount);

        public abstract Builder firstSeen(DateTime firstSeen);

        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract Dot11RecognizedDeviceResponse build();
    }

}
