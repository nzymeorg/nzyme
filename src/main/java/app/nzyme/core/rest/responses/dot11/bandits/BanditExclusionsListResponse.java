package app.nzyme.core.rest.responses.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import java.util.List;

@AutoValue
public abstract class BanditExclusionsListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("exclusions")
    public abstract List<BanditExclusionResponse> exclusions();

    public static BanditExclusionsListResponse create(long total, List<BanditExclusionResponse> exclusions) {
        return builder()
                .total(total)
                .exclusions(exclusions)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BanditExclusionsListResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder total(long total);

        public abstract Builder exclusions(List<BanditExclusionResponse> exclusions);

        public abstract BanditExclusionsListResponse build();
    }

}
