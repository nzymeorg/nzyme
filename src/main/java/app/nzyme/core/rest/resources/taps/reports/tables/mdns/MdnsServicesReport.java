package app.nzyme.core.rest.resources.taps.reports.tables.mdns;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import java.util.List;

@AutoValue
public abstract class MdnsServicesReport {

    public abstract List<MdnsServiceReport> services();

    @JsonCreator
    public static MdnsServicesReport create(@JsonProperty("services") List<MdnsServiceReport> services) {
        return builder()
                .services(services)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_MdnsServicesReport.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder services(List<MdnsServiceReport> services);

        public abstract MdnsServicesReport build();
    }
}
