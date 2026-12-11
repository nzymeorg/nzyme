package app.nzyme.core.rest.responses.locations;

import app.nzyme.core.floorplans.FloorPlans;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.UUID;

@Schema(description = "The access point of a building that a BSSID is assigned to.")
@AutoValue
public abstract class BssidAccessPointResponse {

    @JsonProperty("infrastructure_id")
    public abstract UUID infrastructureId();

    @JsonProperty("name")
    public abstract String name();

    @JsonProperty("location_id")
    public abstract UUID locationId();

    @JsonProperty("location_name")
    public abstract String locationName();

    @JsonProperty("floor_id")
    public abstract UUID floorId();

    @JsonProperty("floor_number")
    public abstract long floorNumber();

    @Nullable
    @JsonProperty("floor_name")
    public abstract String floorName();

    public static BssidAccessPointResponse create(FloorPlans.AccessPointOfBssid accessPoint) {
        return builder()
                .infrastructureId(accessPoint.infrastructureId())
                .name(accessPoint.name())
                .locationId(accessPoint.locationId())
                .locationName(accessPoint.locationName())
                .floorId(accessPoint.floorId())
                .floorNumber(accessPoint.floorNumber())
                .floorName(accessPoint.floorName())
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BssidAccessPointResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder infrastructureId(UUID infrastructureId);

        public abstract Builder name(String name);

        public abstract Builder locationId(UUID locationId);

        public abstract Builder locationName(String locationName);

        public abstract Builder floorId(UUID floorId);

        public abstract Builder floorNumber(long floorNumber);

        public abstract Builder floorName(String floorName);

        public abstract BssidAccessPointResponse build();
    }

}
