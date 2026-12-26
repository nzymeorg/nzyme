package app.nzyme.core.dot11.bandits;

import jakarta.annotation.Nullable;

import java.util.List;

public record BanditDefinition(BanditSource source,
                               String id,
                               String name,
                               @Nullable String description,
                               @Nullable String level,
                               List<BanditRule> rules) { }
