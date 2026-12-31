package app.nzyme.core.rest.responses.dot11.devices;

import app.nzyme.core.rest.responses.dot11.Dot11MacAddressResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import org.joda.time.DateTime;

@AutoValue
public abstract class Dot11DeviceBssidResponse {

    @JsonProperty("bssid")
    public abstract Dot11MacAddressResponse bssid();

    @Schema(description = "Number of selected taps that recognized the device at the BSSID.")
    @JsonProperty("tap_count")
    public abstract int tapCount();

    @JsonProperty("first_seen")
    public abstract DateTime firstSeen();

    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    public static Dot11DeviceBssidResponse create(Dot11MacAddressResponse bssid,
                                                  int tapCount,
                                                  DateTime firstSeen,
                                                  DateTime lastSeen) {
        return builder()
                .bssid(bssid)
                .tapCount(tapCount)
                .firstSeen(firstSeen)
                .lastSeen(lastSeen)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11DeviceBssidResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder bssid(Dot11MacAddressResponse bssid);

        public abstract Builder tapCount(int tapCount);

        public abstract Builder firstSeen(DateTime firstSeen);

        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract Dot11DeviceBssidResponse build();
    }

}
