package app.nzyme.core.rest.responses.locations;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

import java.util.UUID;

@AutoValue
public abstract class BuildingTapResponse {

    @JsonProperty("uuid")
    public abstract UUID uuid();

    @JsonProperty("name")
    public abstract String name();

    @JsonProperty("is_online")
    public abstract boolean isOnline();

    @Nullable
    @JsonProperty("location_id")
    public abstract UUID locationId();

    @Nullable
    @JsonProperty("location_name")
    public abstract String locationName();

    @Nullable
    @JsonProperty("floor_id")
    public abstract UUID floorId();

    @Nullable
    @JsonProperty("x")
    public abstract Double x();

    @Nullable
    @JsonProperty("y")
    public abstract Double y();

    @Nullable
    @JsonProperty("attachment")
    public abstract TapAttachmentResponse attachment();

    public static BuildingTapResponse create(UUID uuid, String name, boolean isOnline, UUID locationId, String locationName, UUID floorId, Double x, Double y, TapAttachmentResponse attachment) {
        return builder()
                .uuid(uuid)
                .name(name)
                .isOnline(isOnline)
                .locationId(locationId)
                .locationName(locationName)
                .floorId(floorId)
                .x(x)
                .y(y)
                .attachment(attachment)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BuildingTapResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder name(String name);

        public abstract Builder isOnline(boolean isOnline);

        public abstract Builder locationId(UUID locationId);

        public abstract Builder locationName(String locationName);

        public abstract Builder floorId(UUID floorId);

        public abstract Builder x(Double x);

        public abstract Builder y(Double y);

        public abstract Builder attachment(TapAttachmentResponse attachment);

        public abstract BuildingTapResponse build();
    }

}
