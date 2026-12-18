package app.nzyme.core.rest.responses.dot11;

import app.nzyme.core.dot11.db.monitoring.MonitoredSSID;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import org.joda.time.DateTime;

import java.util.UUID;

@AutoValue
public abstract class SignalWaterfallMonitoredNetworkResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("ssid")
    public abstract String ssid();

    @JsonProperty("created_at")
    public abstract DateTime createdAt();

    public static SignalWaterfallMonitoredNetworkResponse create(MonitoredSSID network) {
        return new AutoValue_SignalWaterfallMonitoredNetworkResponse(
                network.uuid(), network.ssid(), network.createdAt()
        );
    }

}
