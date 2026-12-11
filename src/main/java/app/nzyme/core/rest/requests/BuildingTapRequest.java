package app.nzyme.core.rest.requests;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.UUID;

@Schema(description = "Placement of a tap in a building. A tap with a position or an attachment is moved to the location.")
@AutoValue
public abstract class BuildingTapRequest {

    @Nullable
    public abstract UUID uuid();

    @Nullable
    public abstract UUID floorId();

    @Nullable
    public abstract Double x();

    @Nullable
    public abstract Double y();

    @Nullable
    public abstract TapAttachmentRequest attachment();

    @JsonCreator
    public static BuildingTapRequest create(@Schema(description = "UUID of the tap.", requiredMode = Schema.RequiredMode.REQUIRED)
                                            @JsonProperty("uuid") UUID uuid,
                                            @Schema(description = "UUID of the floor the tap is placed on. Ignored for a tap without coordinates.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                            @JsonProperty("floor_id") UUID floorId,
                                            @Schema(description = "Position on the floor in meters.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                            @JsonProperty("x") Double x,
                                            @Schema(description = "Position on the floor in meters.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                            @JsonProperty("y") Double y,
                                            @Schema(description = "Attachment to a device or a connection. Omitted for a tap that is not attached.", requiredMode = Schema.RequiredMode.NOT_REQUIRED)
                                            @JsonProperty("attachment") TapAttachmentRequest attachment) {
        return builder()
                .uuid(uuid)
                .floorId(floorId)
                .x(x)
                .y(y)
                .attachment(attachment)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_BuildingTapRequest.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder uuid(UUID uuid);

        public abstract Builder floorId(UUID floorId);

        public abstract Builder x(Double x);

        public abstract Builder y(Double y);

        public abstract Builder attachment(TapAttachmentRequest attachment);

        public abstract BuildingTapRequest build();
    }

}
