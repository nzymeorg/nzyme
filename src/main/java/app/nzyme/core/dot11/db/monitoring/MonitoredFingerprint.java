package app.nzyme.core.dot11.db.monitoring;

import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

import java.util.UUID;

@AutoValue
public abstract class MonitoredFingerprint {

    public abstract long monitoredNetworkBSSIDId();
    public abstract UUID uuid();
    public abstract String fingerprint();

    // The stored JSON of the parameter values. Null if no tap had reported them when the fingerprint was added.
    @Nullable
    public abstract String parameters();

    // Fingerprints.IN_BEACONS, Fingerprints.IN_PROBE_RESPONSES or both.
    public abstract int frameTypes();

    public static MonitoredFingerprint create(long monitoredNetworkBSSIDId, UUID uuid, String fingerprint, @Nullable String parameters, int frameTypes) {
        return builder()
                .monitoredNetworkBSSIDId(monitoredNetworkBSSIDId)
                .uuid(uuid)
                .fingerprint(fingerprint)
                .parameters(parameters)
                .frameTypes(frameTypes)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_MonitoredFingerprint.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder monitoredNetworkBSSIDId(long monitoredNetworkBSSIDId);

        public abstract Builder uuid(UUID uuid);

        public abstract Builder fingerprint(String fingerprint);

        public abstract Builder parameters(@Nullable String parameters);

        public abstract Builder frameTypes(int frameTypes);

        public abstract MonitoredFingerprint build();
    }

}
