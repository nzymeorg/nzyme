package app.nzyme.core.dot11.advertisements;

import app.nzyme.core.tables.dot11.Dot11Table;
import app.nzyme.plugin.RegistryKey;
import app.nzyme.plugin.rest.configuration.ConfigurationEntryConstraint;

import java.util.ArrayList;
import java.util.Optional;

public class AdvertisementDetectionRegistryKeys {

    public static final RegistryKey MULTIPLE_SSIDS_ENABLED =
            booleanKey("dot11_advertisement_detection_multiple_ssids_enabled", true);

    // A tap counts no more names per BSSID.
    public static final RegistryKey MULTIPLE_SSIDS_MINIMUM_SSIDS =
            numberKey("dot11_advertisement_detection_multiple_ssids_minimum_ssids", 2, Dot11Table.MAX_RECENT_SSIDS, 3);

    public static final RegistryKey ALERT_ON_MULTIPLE_SSIDS =
            booleanKey("dot11_advertisement_detection_alert_on_multiple_ssids", false);

    public static final RegistryKey BEACON_SWARM_ENABLED =
            booleanKey("dot11_advertisement_detection_beacon_swarm_enabled", true);

    public static final RegistryKey BEACON_SWARM_MINIMUM_NETWORKS_OF_ONE_FINGERPRINT = numberKey(
            "dot11_advertisement_detection_beacon_swarm_minimum_networks_of_one_fingerprint", 3, 500, 10);

    public static final RegistryKey BEACON_SWARM_MINIMUM_NETWORKS =
            numberKey("dot11_advertisement_detection_beacon_swarm_minimum_networks", 5, 500, 25);

    public static final RegistryKey BEACON_SWARM_MINIMUM_BSSIDS_OF_ONE_FINGERPRINT = numberKey(
            "dot11_advertisement_detection_beacon_swarm_minimum_bssids_of_one_fingerprint", 5, 500, 40);

    public static final RegistryKey ALERT_ON_BEACON_SWARM =
            booleanKey("dot11_advertisement_detection_alert_on_beacon_swarm", false);

    public static final RegistryKey[] DETECTIONS = {
            MULTIPLE_SSIDS_ENABLED, MULTIPLE_SSIDS_MINIMUM_SSIDS, BEACON_SWARM_ENABLED,
            BEACON_SWARM_MINIMUM_NETWORKS_OF_ONE_FINGERPRINT, BEACON_SWARM_MINIMUM_NETWORKS,
            BEACON_SWARM_MINIMUM_BSSIDS_OF_ONE_FINGERPRINT
    };
    public static final RegistryKey[] ALERTS = { ALERT_ON_MULTIPLE_SSIDS, ALERT_ON_BEACON_SWARM };
    public static final RegistryKey[] ALL = {
            MULTIPLE_SSIDS_ENABLED, MULTIPLE_SSIDS_MINIMUM_SSIDS, ALERT_ON_MULTIPLE_SSIDS, BEACON_SWARM_ENABLED,
            BEACON_SWARM_MINIMUM_NETWORKS_OF_ONE_FINGERPRINT, BEACON_SWARM_MINIMUM_NETWORKS,
            BEACON_SWARM_MINIMUM_BSSIDS_OF_ONE_FINGERPRINT, ALERT_ON_BEACON_SWARM
    };

    private static RegistryKey booleanKey(String key, boolean defaultValue) {
        return RegistryKey.create(
                key,
                Optional.of(new ArrayList<>() {{
                    add(ConfigurationEntryConstraint.createSimpleBooleanConstraint());
                }}),
                Optional.of(String.valueOf(defaultValue))
        );
    }

    private static RegistryKey numberKey(String key, int min, int max, int defaultValue) {
        return RegistryKey.create(
                key,
                Optional.of(new ArrayList<>() {{
                    add(ConfigurationEntryConstraint.createNumberRangeConstraint(min, max));
                }}),
                Optional.of(String.valueOf(defaultValue))
        );
    }

}
