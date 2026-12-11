package app.nzyme.core.floorplans.db;

import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.UUID;

public record InfrastructureEntry(long id,
                                  UUID uuid,
                                  UUID floorId,
                                  String deviceType,
                                  @Nullable String typeLabel,
                                  String name,
                                  @Nullable String macAddress,
                                  double x,
                                  double y,
                                  DateTime createdAt,
                                  DateTime updatedAt) { }
