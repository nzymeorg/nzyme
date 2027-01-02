package app.nzyme.core.monitors.connect;

import app.nzyme.core.monitors.MonitorType;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

public record MonitorDefinition(String id,
                                String name,
                                @Nullable String description,
                                @Nullable String guidance,
                                @Nullable String category,
                                @Nullable String level,
                                MonitorType type,
                                String filters,
                                int triggerCondition,
                                int interval,
                                int lookback,
                                boolean alertingEnabled,
                                @Nullable DateTime addedAt) { }
