package app.nzyme.core.dot11.fingerprints;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

import static app.nzyme.core.dot11.fingerprints.FingerprintParameter.*;

/*
 * A lower resolution leaves out the parameters that change most often for the same access point. Access points are
 * recorded with their fingerprint at the high resolution only. What it is at the lower ones is calculated from its
 * parameters, and also stored next to them (dot11_fingerprints), so that access points can be searched by it. A
 * change of what a resolution leaves out has to calculate those stored fingerprints again.
 */
public enum FingerprintResolution {

    HIGH("High", EnumSet.noneOf(FingerprintParameter.class)),

    // Without what follows the radio environment: the clients of the access point and its neighbors.
    MEDIUM("Medium", EnumSet.of(SHORT_PREAMBLE, SHORT_SLOT_TIME, HT_CAPABILITIES)),

    // Also without what some access points send differently in beacons and probe responses.
    LOW("Low", EnumSet.of(SHORT_PREAMBLE, SHORT_SLOT_TIME, HT_CAPABILITIES, VHT_CAPABILITIES, HE_CAPABILITIES,
            EXTENDED_CAPABILITIES, WPS));

    private final String title;
    private final Set<FingerprintParameter> excluded;

    FingerprintResolution(String title, Set<FingerprintParameter> excluded) {
        this.title = title;
        this.excluded = excluded;
    }

    public String title() {
        return title;
    }

    public Set<FingerprintParameter> excluded() {
        return excluded;
    }

    public boolean includes(FingerprintParameter parameter) {
        return !excluded.contains(parameter);
    }

    public static Optional<FingerprintResolution> ofName(String name) {
        return Arrays.stream(values()).filter(resolution -> resolution.name().equalsIgnoreCase(name)).findFirst();
    }

}
