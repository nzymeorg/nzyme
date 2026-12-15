package app.nzyme.core.assets.recognition.definitions;

import jakarta.annotation.Nullable;

import java.util.List;

public record DeviceDefinition(String id,
                               String name,
                               String categoryId,
                               @Nullable String vendor,
                               @Nullable String parentId,
                               @Nullable String description,
                               boolean vampire,
                               @Nullable String vampireReason,
                               int threshold,
                               int evidenceWindowDays,
                               List<Indicator> indicators) { }
