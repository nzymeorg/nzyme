package app.nzyme.core.rest.responses.dot11.devices;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class Dot11DeviceExclusionsListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("exclusions")
    public abstract List<Dot11DeviceExclusionResponse> exclusions();

    public static Dot11DeviceExclusionsListResponse create(long total,
                                                           List<Dot11DeviceExclusionResponse> exclusions) {
        return builder()
                .total(total)
                .exclusions(exclusions)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11DeviceExclusionsListResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder total(long total);

        public abstract Builder exclusions(List<Dot11DeviceExclusionResponse> exclusions);

        public abstract Dot11DeviceExclusionsListResponse build();
    }

}
