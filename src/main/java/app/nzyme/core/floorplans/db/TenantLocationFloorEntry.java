package app.nzyme.core.floorplans.db;

import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.UUID;

public record TenantLocationFloorEntry(long id,
                                       UUID uuid,
                                       UUID locationId,
                                       long number,
                                       @Nullable String name,
                                       float ceilingHeight,
                                       float pathLossExponent,
                                       @Nullable UUID layoutFloorId,
                                       DateTime createdAt,
                                       DateTime updatedAt) {

    public UUID layoutSourceId() {
        return layoutFloorId == null ? uuid : layoutFloorId;
    }

}
