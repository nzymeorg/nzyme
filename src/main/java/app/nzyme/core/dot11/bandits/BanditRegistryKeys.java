package app.nzyme.core.dot11.bandits;

import app.nzyme.plugin.RegistryKey;
import app.nzyme.plugin.rest.configuration.ConfigurationEntryConstraint;

import java.util.ArrayList;
import java.util.Optional;

public class BanditRegistryKeys {

    public static final RegistryKey DETECTION_ENABLED = booleanKey("dot11_bandits_detection_enabled", true);

    public static final RegistryKey CONNECT_ENABLED = booleanKey("dot11_bandits_connect_enabled", true);

    // The key is from the time Nzyme shipped its own bandit definitions. Tenants have values stored under it.
    public static final RegistryKey ALERT_ON_CONNECT = booleanKey("dot11_bandits_alert_on_built_in", false);

    public static final RegistryKey ALERT_ON_CUSTOM = booleanKey("dot11_bandits_alert_on_custom", false);

    public static final RegistryKey[] ALL = {
            DETECTION_ENABLED, CONNECT_ENABLED, ALERT_ON_CONNECT, ALERT_ON_CUSTOM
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

}
