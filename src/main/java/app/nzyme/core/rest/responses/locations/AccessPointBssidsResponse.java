package app.nzyme.core.rest.responses.locations;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@AutoValue
public abstract class AccessPointBssidsResponse {

    @Schema(description = "The passed BSSIDs.")
    @JsonProperty("bssids")
    public abstract List<AccessPointBssidResponse> bssids();

    @Schema(description = "Other BSSIDs that were recorded in the last 24 hours and that are likely the same device "
            + "as one of the passed ones.")
    @JsonProperty("similar")
    public abstract List<AccessPointBssidResponse> similar();

    @Schema(description = "True if more than 50 similar BSSIDs were recorded. The list then holds 50 of them.")
    @JsonProperty("similar_limited")
    public abstract boolean similarLimited();

    public static AccessPointBssidsResponse create(List<AccessPointBssidResponse> bssids,
                                                   List<AccessPointBssidResponse> similar,
                                                   boolean similarLimited) {
        return builder()
                .bssids(bssids)
                .similar(similar)
                .similarLimited(similarLimited)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_AccessPointBssidsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder bssids(List<AccessPointBssidResponse> bssids);

        public abstract Builder similar(List<AccessPointBssidResponse> similar);

        public abstract Builder similarLimited(boolean similarLimited);

        public abstract AccessPointBssidsResponse build();
    }

}
