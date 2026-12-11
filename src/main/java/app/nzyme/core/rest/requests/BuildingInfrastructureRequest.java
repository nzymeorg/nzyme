package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.UUID;

@Schema(description = "An infrastructure device of a building.")
@AutoValue
public abstract class BuildingInfrastructureRequest {

    @Nullable
    public abstract UUID id();

    @Nullable
    public abstract UUID floorId();

    @Nullable
    public abstract String type();

    @Nullable
    public abstract String typeLabel();

    @Nullable
    public abstract String name();

    @Nullable
    public abstract String macAddress();

    @Nullable
    public abstract Double x();

    @Nullable
    public abstract Double y();

    @Nullable
    public abstract List<String> bssids();

    @JsonCreator
    public static BuildingInfrastructureRequest create(@Schema(description = "UUID of the device. A UUID that is not known yet creates a device with it.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                       @JsonProperty("id") UUID id,
                                                       @Schema(description = "UUID of the floor the device is on.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                       @JsonProperty("floor_id") UUID floorId,
                                                       @Schema(description = "SWITCH, ROUTER, FIREWALL, ISP_HANDOFF, ACCESS_POINT or OTHER.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                       @JsonProperty("type") String type,
                                                       @Schema(description = "What a device of the type OTHER is, for example a camera. Up to 64 characters.", nullable = true)
                                                       @JsonProperty("type_label") String typeLabel,
                                                       @Schema(description = "Name of the device. Up to 128 characters.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                       @JsonProperty("name") String name,
                                                       @Schema(description = "MAC address of the wired interface of the device, if it is known.", example = "00:1B:44:11:3A:B7", nullable = true)
                                                       @JsonProperty("mac_address") String macAddress,
                                                       @Schema(description = "Position on the floor in meters.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                       @JsonProperty("x") Double x,
                                                       @Schema(description = "Position on the floor in meters.", requiredMode = Schema.RequiredMode.REQUIRED)
                                                       @JsonProperty("y") Double y,
                                                       @Schema(description = "The BSSIDs of the networks an access point serves. Only access points have them, up to 64. A BSSID can be assigned to one access point of a tenant.", nullable = true)
                                                       @JsonProperty("bssids") List<String> bssids) {
        return builder()
                .id(id)
                .floorId(floorId)
                .type(type)
                .typeLabel(typeLabel)
                .name(name)
                .macAddress(macAddress)
                .x(x)
                .y(y)
                .bssids(bssids)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BuildingInfrastructureRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder id(UUID id);

        public abstract Builder floorId(UUID floorId);

        public abstract Builder type(String type);

        public abstract Builder typeLabel(String typeLabel);

        public abstract Builder name(String name);

        public abstract Builder macAddress(String macAddress);

        public abstract Builder x(Double x);

        public abstract Builder y(Double y);

        public abstract Builder bssids(List<String> bssids);

        public abstract BuildingInfrastructureRequest build();
    }

}
