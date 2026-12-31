package app.nzyme.core.rest.responses.dot11.devices;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class Dot11DeviceBssidsResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("bssids")
    public abstract List<Dot11DeviceBssidResponse> bssids();

    public static Dot11DeviceBssidsResponse create(long total,
                                                   List<Dot11DeviceBssidResponse> bssids) {
        return builder()
                .total(total)
                .bssids(bssids)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11DeviceBssidsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder total(long total);

        public abstract Builder bssids(List<Dot11DeviceBssidResponse> bssids);

        public abstract Dot11DeviceBssidsResponse build();
    }

}
