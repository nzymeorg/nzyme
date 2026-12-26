package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

@AutoValue
public abstract class BanditSenderResponse {

    @Schema(description = "Identifies the sender among the senders of the detection and is passed to the location "
            + "endpoint. It is built from the clock of the sender and changes when the clock moves.")
    @JsonProperty("id")
    public abstract String id();

    @Schema(description = "Random name of the sender. A sender keeps its name while its clock moves, and has the "
            + "same name at every BSSID of the tenant it sends from. Null for a sender that was last recorded "
            + "before senders were named.")
    @Nullable
    @JsonProperty("name")
    public abstract String name();

    @Schema(description = "How the timestamps in the frames of the sender behave. RUNNING: they count the time "
            + "since the device started, and the sender is known by that start time. FIXED: they stand still or "
            + "move very slowly, and the sender is known by their value.",
            allowableValues = { "RUNNING", "FIXED" })
    @JsonProperty("clock")
    public abstract String clock();

    @Schema(description = "When the sending device started, calculated from the timestamps of the frames it sent "
            + "last. The clock of a device drifts, so the time moves by seconds over days. Null for a sender "
            + "with a fixed clock.")
    @Nullable
    @JsonProperty("started_at")
    public abstract DateTime startedAt();

    @Schema(description = "Timestamp of the frames a sender with a fixed clock sent last, as the unsigned number "
            + "of microseconds that the frames hold, rounded to the second. A string, because the number can be "
            + "larger than a JSON number holds exactly. Null for a sender with a running clock.")
    @Nullable
    @JsonProperty("fixed_timestamp")
    public abstract String fixedTimestamp();

    @Schema(description = "When a tap first reported the sender, in the seven days that are listed.")
    @JsonProperty("first_seen")
    public abstract DateTime firstSeen();

    @Schema(description = "When a tap last reported the sender.")
    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    @Schema(description = "Number of taps, of those the calling user can access, that recorded the sender.")
    @JsonProperty("tap_count")
    public abstract int tapCount();

    @Schema(description = "Signal strength at the tap that received the sender strongest when it was last seen, "
            + "in dBm.")
    @Nullable
    @JsonProperty("signal_strength")
    public abstract Integer signalStrength();

    @Schema(description = "True when the sender was recorded together with another sender of the BSSID, in "
            + "three or more periods of five minutes. Such senders are usually separate devices. A device that "
            + "restarts becomes a new sender, so senders that were never recorded together can be one device.")
    @JsonProperty("seen_with_others")
    public abstract boolean seenWithOthers();

    @Schema(description = "Number of other BSSIDs with a detected bandit at which a sender with the same clock "
            + "was recorded in the same five minutes. A device has one clock for all the BSSIDs it sends from, "
            + "so these are likely the same device. Devices of the same kind can share a fixed timestamp. Null "
            + "when the senders could not be compared in time.")
    @Nullable
    @JsonProperty("other_bssids")
    public abstract Integer otherBssids();

    public static BanditSenderResponse create(String id,
                                              @Nullable String name,
                                              String clock,
                                              @Nullable DateTime startedAt,
                                              @Nullable String fixedTimestamp,
                                              DateTime firstSeen,
                                              DateTime lastSeen,
                                              int tapCount,
                                              @Nullable Integer signalStrength,
                                              boolean seenWithOthers,
                                              @Nullable Integer otherBssids) {
        return new AutoValue_BanditSenderResponse(id, name, clock, startedAt, fixedTimestamp, firstSeen, lastSeen,
                tapCount, signalStrength, seenWithOthers, otherBssids);
    }

}
