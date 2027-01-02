package app.nzyme.core.monitors.connect;

import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

public record UnsupportedMonitorDefinition(String id,
                                           String name,
                                           @Nullable String description,
                                           @Nullable String category,
                                           @Nullable String level,
                                           String type,
                                           int triggerCondition,
                                           int interval,
                                           int lookback,
                                           boolean alertingEnabled,
                                           @Nullable DateTime addedAt) { }
