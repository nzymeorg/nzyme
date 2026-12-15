package app.nzyme.core.assets.recognition.db;

import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;
import java.util.UUID;

public record RecognitionExclusionEntry(long id,
                                        UUID uuid,
                                        UUID organizationId,
                                        UUID tenantId,
                                        String name,
                                        @Nullable String description,
                                        boolean enabled,
                                        String effect,
                                        @Nullable String mac,
                                        @Nullable String addressCidr,
                                        @Nullable UUID segmentUuid,
                                        List<String> definitionIds,
                                        List<String> categoryIds,
                                        long matchCount,
                                        @Nullable DateTime lastMatchedAt,
                                        @Nullable UUID createdByUserId,
                                        @Nullable String createdByName,
                                        @Nullable String createdByEmail,
                                        DateTime createdAt,
                                        DateTime updatedAt) { }
