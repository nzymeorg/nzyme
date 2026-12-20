package app.nzyme.core.rest.responses.dot11.monitoring.configimport;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

@AutoValue
public abstract class CountryImportDataResponse {

    @JsonProperty("country_code")
    public abstract String countryCode();

    @JsonProperty("exists")
    public abstract boolean exists();

    public static CountryImportDataResponse create(String countryCode, boolean exists) {
        return builder()
                .countryCode(countryCode)
                .exists(exists)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_CountryImportDataResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder countryCode(String countryCode);

        public abstract Builder exists(boolean exists);

        public abstract CountryImportDataResponse build();
    }

}
