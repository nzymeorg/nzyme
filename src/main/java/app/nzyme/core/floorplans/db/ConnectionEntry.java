package app.nzyme.core.floorplans.db;

import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.UUID;

public record ConnectionEntry(long id,
                              UUID uuid,
                              UUID locationId,
                              UUID infrastructureAId,
                              UUID infrastructureBId,
                              @Nullable Integer speedMbps,
                              DateTime createdAt,
                              DateTime updatedAt) { }
