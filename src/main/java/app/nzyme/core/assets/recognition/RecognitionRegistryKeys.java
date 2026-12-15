package app.nzyme.core.assets.recognition;

import app.nzyme.plugin.RegistryKey;
import app.nzyme.plugin.rest.configuration.ConfigurationEntryConstraint;

import java.util.ArrayList;
import java.util.Optional;

public class RecognitionRegistryKeys {

    public static final RegistryKey RETENTION_TIME_DAYS = RegistryKey.create(
            "assets_recognition_retention_time_days",
            Optional.of(new ArrayList<>() {{
                add(ConfigurationEntryConstraint.createNumberRangeConstraint(1, 3650));
            }}),
            Optional.of("365"),
            false
    );

    public static final RegistryKey VAMPIRE_FINDINGS_RETENTION_TIME_DAYS = RegistryKey.create(
            "assets_vampire_findings_retention_time_days",
            Optional.of(new ArrayList<>() {{
                add(ConfigurationEntryConstraint.createNumberRangeConstraint(1, 3650));
            }}),
            Optional.of("365"),
            false
    );

}
