package app.nzyme.core.rest.responses.locations;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import java.util.UUID;

@AutoValue
public abstract class BssidMonitoredNetworkResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("ssid")
    public abstract String ssid();

    public static BssidMonitoredNetworkResponse create(UUID uuid, String ssid) {
        return builder()
                .uuid(uuid)
                .ssid(ssid)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BssidMonitoredNetworkResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder ssid(String ssid);

        public abstract BssidMonitoredNetworkResponse build();
    }

}
