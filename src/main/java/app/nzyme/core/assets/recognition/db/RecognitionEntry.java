package app.nzyme.core.assets.recognition.db;

import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;
import java.util.UUID;

public record RecognitionEntry(long id,
                               UUID uuid,
                               UUID organizationId,
                               UUID tenantId,
                               String mac,
                               String definitionId,
                               String definitionName,
                               String categoryId,
                               String categoryName,
                               @Nullable String vendor,
                               List<String> ancestorIds,
                               List<String> ancestorNames,
                               boolean vampire,
                               boolean conflicting,
                               int score,
                               int threshold,
                               List<RecognitionEvidenceEntry> evidence,
                               long definitionsVersion,
                               DateTime firstRecognizedAt,
                               DateTime lastConfirmedAt,
                               @Nullable DateTime endedAt,
                               @Nullable String endReason) { }
