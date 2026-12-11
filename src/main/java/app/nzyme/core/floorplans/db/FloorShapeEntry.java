package app.nzyme.core.floorplans.db;

import jakarta.annotation.Nullable;

import java.util.List;
import java.util.UUID;

// Points are [x, y] pairs in meters.
public record FloorShapeEntry(UUID uuid,
                              UUID floorId,
                              String kind,
                              @Nullable String outdoorType,
                              @Nullable String name,
                              boolean closed,
                              @Nullable Float pathLossExponent,
                              List<double[]> points,
                              @Nullable String roomUse,
                              @Nullable String color,
                              @Nullable String landmarkType) { }
