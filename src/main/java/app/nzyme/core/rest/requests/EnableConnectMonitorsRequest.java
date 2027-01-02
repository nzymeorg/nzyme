package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.UUID;

@Schema(description = "Body for enabling the monitors of several monitor definitions for a tenant.")
@AutoValue
public abstract class EnableConnectMonitorsRequest {

    @Nullable
    public abstract UUID organizationId();

    @Nullable
    public abstract UUID tenantId();

    @Nullable
    public abstract List<String> ids();

    @JsonCreator
    public static EnableConnectMonitorsRequest create(@Schema(description = "Organization UUID.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                      @JsonProperty("organization_id") UUID organizationId,
                                                      @Schema(description = "Tenant UUID.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                      @JsonProperty("tenant_id") UUID tenantId,
                                                      @Schema(description = "IDs of the definitions. At most 250.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                      @JsonProperty("ids") List<String> ids) {
        return builder()
                .organizationId(organizationId)
                .tenantId(tenantId)
                .ids(ids)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_EnableConnectMonitorsRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder organizationId(UUID organizationId);
        public abstract Builder tenantId(UUID tenantId);
        public abstract Builder ids(List<String> ids);
        public abstract EnableConnectMonitorsRequest build();
    }

}
