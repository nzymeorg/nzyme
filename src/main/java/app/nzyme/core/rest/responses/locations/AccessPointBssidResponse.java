package app.nzyme.core.rest.responses.locations;

import app.nzyme.core.rest.responses.dot11.Dot11MacAddressResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class AccessPointBssidResponse {

    @JsonProperty("mac")
    public abstract Dot11MacAddressResponse mac();

    @Schema(description = "Up to 5 SSIDs the BSSID advertised in the last 24 hours, those in the most reports first. "
            + "Empty if it was not recorded or only advertised without a network name.")
    @JsonProperty("ssids")
    public abstract List<String> ssids();

    @Schema(description = "When a tap the calling user can access last recorded the BSSID. Null if none did in the "
            + "last 24 hours.", nullable = true)
    @Nullable
    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    @Schema(description = "The monitored networks of the tenant that expect the BSSID. Null if the calling user does "
            + "not hold the dot11_monitoring_manage feature permission.", nullable = true)
    @Nullable
    @JsonProperty("monitored_networks")
    public abstract List<BssidMonitoredNetworkResponse> monitoredNetworks();

    @Schema(description = "The access point the BSSID is assigned to in the saved buildings of the tenant, at this "
            + "location or another one. Null if it is not assigned.", nullable = true)
    @Nullable
    @JsonProperty("access_point")
    public abstract BssidAccessPointResponse accessPoint();

    public static AccessPointBssidResponse create(Dot11MacAddressResponse mac,
                                                  List<String> ssids,
                                                  @Nullable DateTime lastSeen,
                                                  @Nullable List<BssidMonitoredNetworkResponse> monitoredNetworks,
                                                  @Nullable BssidAccessPointResponse accessPoint) {
        return builder()
                .mac(mac)
                .ssids(ssids)
                .lastSeen(lastSeen)
                .monitoredNetworks(monitoredNetworks)
                .accessPoint(accessPoint)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AccessPointBssidResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder mac(Dot11MacAddressResponse mac);

        public abstract Builder ssids(List<String> ssids);

        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract Builder monitoredNetworks(List<BssidMonitoredNetworkResponse> monitoredNetworks);

        public abstract Builder accessPoint(BssidAccessPointResponse accessPoint);

        public abstract AccessPointBssidResponse build();
    }

}
