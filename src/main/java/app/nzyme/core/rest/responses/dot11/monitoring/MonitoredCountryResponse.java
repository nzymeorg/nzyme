package app.nzyme.core.rest.responses.dot11.monitoring;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import java.util.UUID;

@AutoValue
public abstract class MonitoredCountryResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("country_code")
    public abstract String countryCode();

    public static MonitoredCountryResponse create(UUID uuid, String countryCode) {
        return builder()
                .uuid(uuid)
                .countryCode(countryCode)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_MonitoredCountryResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder countryCode(String countryCode);

        public abstract MonitoredCountryResponse build();
    }

}
