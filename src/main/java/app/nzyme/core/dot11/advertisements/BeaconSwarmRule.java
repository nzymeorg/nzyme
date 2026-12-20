package app.nzyme.core.dot11.advertisements;

import jakarta.annotation.Nullable;

public enum BeaconSwarmRule {

    NETWORKS,
    NETWORKS_OF_ONE_FINGERPRINT,
    BSSIDS_OF_ONE_FINGERPRINT;

    @Nullable
    public static BeaconSwarmRule of(@Nullable String name) {
        if (name == null) {
            return null;
        }

        try {
            return valueOf(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

}
