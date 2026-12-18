package app.nzyme.core.rest.responses.ethernet.spoofing;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

@AutoValue
public abstract class DhcpSpoofingServersBulkActionResponse {

    @Schema(description = "Number of servers the action was applied to.")
    @JsonProperty("affected")
    public abstract int affected();

    public static DhcpSpoofingServersBulkActionResponse create(int affected) {
        return builder()
                .affected(affected)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_DhcpSpoofingServersBulkActionResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder affected(int affected);
        public abstract DhcpSpoofingServersBulkActionResponse build();
    }

}
