package app.nzyme.core.rest.resources.taps.reports.tables.mdns;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class MdnsServiceReport {

    public abstract String responderMac();
    public abstract String responderAddress();
    public abstract String serviceType();
    @Nullable
    public abstract String instance();
    @Nullable
    public abstract String host();
    @Nullable
    public abstract Integer port();
    @Nullable
    public abstract List<String> txt();
    public abstract long count();
    public abstract DateTime firstSeen();
    public abstract DateTime lastSeen();

    @JsonCreator
    public static MdnsServiceReport create(@JsonProperty("responder_mac") String responderMac,
                                           @JsonProperty("responder_address") String responderAddress,
                                           @JsonProperty("service_type") String serviceType,
                                           @JsonProperty("instance") String instance,
                                           @JsonProperty("host") String host,
                                           @JsonProperty("port") Integer port,
                                           @JsonProperty("txt") List<String> txt,
                                           @JsonProperty("count") long count,
                                           @JsonProperty("first_seen") DateTime firstSeen,
                                           @JsonProperty("last_seen") DateTime lastSeen) {
        return builder()
                .responderMac(responderMac)
                .responderAddress(responderAddress)
                .serviceType(serviceType)
                .instance(instance)
                .host(host)
                .port(port)
                .txt(txt)
                .count(count)
                .firstSeen(firstSeen)
                .lastSeen(lastSeen)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_MdnsServiceReport.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder responderMac(String responderMac);
        public abstract Builder responderAddress(String responderAddress);
        public abstract Builder serviceType(String serviceType);
        public abstract Builder instance(String instance);
        public abstract Builder host(String host);
        public abstract Builder port(Integer port);
        public abstract Builder txt(List<String> txt);
        public abstract Builder count(long count);
        public abstract Builder firstSeen(DateTime firstSeen);
        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract MdnsServiceReport build();
    }
}
