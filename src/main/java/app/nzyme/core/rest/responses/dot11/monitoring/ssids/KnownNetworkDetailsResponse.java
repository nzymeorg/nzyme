package app.nzyme.core.rest.responses.dot11.monitoring.ssids;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.UUID;

@AutoValue
public abstract class KnownNetworkDetailsResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("organization_id")
    public abstract UUID organizationId();

    @JsonProperty("tenant_id")
    public abstract UUID tenantId();

    @JsonProperty("ssid")
    public abstract String ssid();

    @JsonProperty("is_approved")
    public abstract boolean isApproved();

    @JsonProperty("is_ignored")
    public abstract boolean isIgnored();

    @JsonProperty("first_seen")
    public abstract DateTime firstSeen();

    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    @Schema(description = "Lower end of the signal strength of the network in dBm. Each access point of the "
            + "network contributes the range that holds 90% of its reports in the hour before the network was last "
            + "seen. This is the lower end of the weakest of them, at the tap that received the network best. Null "
            + "if there is no signal strength, or if the calling user has no access to the tap.")
    @Nullable @JsonProperty("signal_strength_low")
    public abstract Integer signalStrengthLow();

    @Schema(description = "Upper end of the signal strength of the network in dBm: the upper end of the access "
            + "point that the tap received best. Null like the lower end.")
    @Nullable @JsonProperty("signal_strength_high")
    public abstract Integer signalStrengthHigh();

    @Schema(description = "Name of the tap the signal strength was measured at. Null like the lower end.")
    @Nullable @JsonProperty("signal_strength_tap_name")
    public abstract String signalStrengthTapName();

    @Schema(description = "When Nzyme last tried to measure the signal strength. It is not the time the network "
            + "was received at. Null if it has not tried yet.")
    @Nullable @JsonProperty("signal_strength_measured_at")
    public abstract DateTime signalStrengthMeasuredAt();

    public static KnownNetworkDetailsResponse create(UUID uuid, UUID organizationId, UUID tenantId, String ssid, boolean isApproved, boolean isIgnored, DateTime firstSeen, DateTime lastSeen, Integer signalStrengthLow, Integer signalStrengthHigh, String signalStrengthTapName, DateTime signalStrengthMeasuredAt) {
        return builder()
                .uuid(uuid)
                .organizationId(organizationId)
                .tenantId(tenantId)
                .ssid(ssid)
                .isApproved(isApproved)
                .isIgnored(isIgnored)
                .firstSeen(firstSeen)
                .lastSeen(lastSeen)
                .signalStrengthLow(signalStrengthLow)
                .signalStrengthHigh(signalStrengthHigh)
                .signalStrengthTapName(signalStrengthTapName)
                .signalStrengthMeasuredAt(signalStrengthMeasuredAt)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_KnownNetworkDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder organizationId(UUID organizationId);

        public abstract Builder tenantId(UUID tenantId);

        public abstract Builder ssid(String ssid);

        public abstract Builder isApproved(boolean isApproved);

        public abstract Builder isIgnored(boolean isIgnored);

        public abstract Builder firstSeen(DateTime firstSeen);

        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract Builder signalStrengthLow(Integer signalStrengthLow);

        public abstract Builder signalStrengthHigh(Integer signalStrengthHigh);

        public abstract Builder signalStrengthTapName(String signalStrengthTapName);

        public abstract Builder signalStrengthMeasuredAt(DateTime signalStrengthMeasuredAt);

        public abstract KnownNetworkDetailsResponse build();
    }
}
