package app.nzyme.core.rest.responses.ethernet.assets.profile;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import org.joda.time.DateTime;

import javax.annotation.Nullable;
import java.util.List;

@AutoValue
public abstract class AssetMdnsServiceResponse {

    @JsonProperty("service_type")
    public abstract String serviceType();
    @Nullable
    @JsonProperty("instance")
    public abstract String instance();
    @Nullable
    @JsonProperty("host")
    public abstract String host();
    @Nullable
    @JsonProperty("port")
    public abstract Integer port();
    @Nullable
    @JsonProperty("txt")
    public abstract List<String> txt();
    @JsonProperty("count")
    public abstract long count();
    @JsonProperty("first_seen")
    public abstract DateTime firstSeen();
    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    public static AssetMdnsServiceResponse create(String serviceType, String instance, String host, Integer port, List<String> txt, long count, DateTime firstSeen, DateTime lastSeen) {
        return builder()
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
        return new AutoValue_AssetMdnsServiceResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder serviceType(String serviceType);
        public abstract Builder instance(String instance);
        public abstract Builder host(String host);
        public abstract Builder port(Integer port);
        public abstract Builder txt(List<String> txt);
        public abstract Builder count(long count);
        public abstract Builder firstSeen(DateTime firstSeen);
        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract AssetMdnsServiceResponse build();
    }

}
