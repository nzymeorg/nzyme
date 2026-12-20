package app.nzyme.core.rest.responses.dot11;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

@AutoValue
public abstract class SSIDCountryCodeResponse {

    @JsonProperty("country_code")
    public abstract String countryCode();

    @JsonProperty("frames")
    public abstract long frames();

    public static SSIDCountryCodeResponse create(String countryCode, long frames) {
        return builder()
                .countryCode(countryCode)
                .frames(frames)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_SSIDCountryCodeResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder countryCode(String countryCode);

        public abstract Builder frames(long frames);

        public abstract SSIDCountryCodeResponse build();
    }

}
