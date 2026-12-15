package app.nzyme.core.assets.recognition.definitions;

import jakarta.annotation.Nullable;

public record DeviceCategory(String id, String name, @Nullable String description, boolean exclusive) { }
