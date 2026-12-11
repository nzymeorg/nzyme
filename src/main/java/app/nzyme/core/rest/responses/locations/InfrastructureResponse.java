package app.nzyme.core.rest.responses.locations;

import app.nzyme.core.rest.responses.ethernet.EthernetMacAddressResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.UUID;

@AutoValue
public abstract class InfrastructureResponse {

    @JsonProperty("id")
    public abstract UUID id();

    @JsonProperty("floor_id")
    public abstract UUID floorId();

    @JsonProperty("type")
    public abstract String type();

    @Nullable
    @JsonProperty("type_label")
    public abstract String typeLabel();

    @JsonProperty("name")
    public abstract String name();

    @Nullable
    @JsonProperty("mac")
    public abstract EthernetMacAddressResponse mac();

    @JsonProperty("x")
    public abstract double x();

    @JsonProperty("y")
    public abstract double y();

    @Schema(description = "The BSSIDs of the networks an access point serves. Empty for other devices.")
    @JsonProperty("bssids")
    public abstract List<String> bssids();

    public static InfrastructureResponse create(UUID id, UUID floorId, String type, @Nullable String typeLabel, String name,
                                                @Nullable EthernetMacAddressResponse mac, double x, double y,
                                                List<String> bssids) {
        return builder()
                .id(id)
                .floorId(floorId)
                .type(type)
                .typeLabel(typeLabel)
                .name(name)
                .mac(mac)
                .x(x)
                .y(y)
                .bssids(bssids)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_InfrastructureResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(UUID id);

        public abstract Builder floorId(UUID floorId);

        public abstract Builder type(String type);

        public abstract Builder typeLabel(String typeLabel);

        public abstract Builder name(String name);

        public abstract Builder mac(EthernetMacAddressResponse mac);

        public abstract Builder x(double x);

        public abstract Builder y(double y);

        public abstract Builder bssids(List<String> bssids);

        public abstract InfrastructureResponse build();
    }

}
