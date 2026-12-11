package app.nzyme.core.floorplans.db;

import jakarta.annotation.Nullable;

import java.util.UUID;

public record TapAttachmentEntry(UUID uuid,
                                 UUID tapUuid,
                                 String attachmentType,
                                 @Nullable UUID infrastructureId,
                                 @Nullable UUID connectionId) { }
