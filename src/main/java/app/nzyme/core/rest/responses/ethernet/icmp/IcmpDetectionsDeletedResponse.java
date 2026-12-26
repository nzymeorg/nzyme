package app.nzyme.core.rest.responses.ethernet.icmp;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

@AutoValue
public abstract class IcmpDetectionsDeletedResponse {

    @JsonProperty("deleted")
    public abstract int deleted();

    @JsonProperty("redirects")
    public abstract int redirects();

    @JsonProperty("traceroutes")
    public abstract int traceroutes();

    @JsonProperty("tunnels")
    public abstract int tunnels();

    public static IcmpDetectionsDeletedResponse create(int deleted, int redirects, int traceroutes, int tunnels) {
        return builder()
                .deleted(deleted)
                .redirects(redirects)
                .traceroutes(traceroutes)
                .tunnels(tunnels)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_IcmpDetectionsDeletedResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder deleted(int deleted);

        public abstract Builder redirects(int redirects);

        public abstract Builder traceroutes(int traceroutes);

        public abstract Builder tunnels(int tunnels);

        public abstract IcmpDetectionsDeletedResponse build();
    }

}
