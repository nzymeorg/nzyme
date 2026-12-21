package app.nzyme.core.dot11.fingerprints;

import jakarta.annotation.Nullable;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static app.nzyme.core.dot11.fingerprints.FingerprintParameter.*;

/*
 * Fingerprints at the lower resolutions are also stored (dot11_fingerprints). A change of what a resolution leaves
 * out needs a change set that clears them: the node calculates the missing ones when it starts.
 * Everything a resolution leaves out, the next lower one has to leave out too.
 */
public enum FingerprintResolution {

    HIGH("High", EnumSet.noneOf(FingerprintParameter.class), List.of(), EnumSet.noneOf(FingerprintParameter.class)),

    MEDIUM("Medium", EnumSet.of(SHORT_PREAMBLE, SHORT_SLOT_TIME, WPS), List.of(
            new ExcludedField(HT_CAPABILITIES, "Supported Channel Width", 0, 0x02),
            new ExcludedField(HT_CAPABILITIES, "SM Power Save", 0, 0x0c),
            new ExcludedField(HT_CAPABILITIES, "Short Guard Interval for 40 MHz", 0, 0x40),
            new ExcludedField(HT_CAPABILITIES, "DSSS/CCK Mode in 40 MHz", 1, 0x10),
            new ExcludedField(HT_CAPABILITIES, "MCS 32", 7, 0x01),
            new ExcludedField(VHT_CAPABILITIES, "Beamformee STS Capability", 1, 0xe0),
            // The value starts with the number of the element extension.
            new ExcludedField(HE_CAPABILITIES, "TWT Responder Support", 1, 0x04),
            new ExcludedField(HE_CAPABILITIES, "40 MHz Channel Width in 2.4 GHz", 7, 0x02),
            new ExcludedField(EXTENDED_CAPABILITIES, "20/40 BSS Coexistence Management", 0, 0x01)
    ), EnumSet.of(EXTENDED_CAPABILITIES)),

    LOW("Low", EnumSet.of(SHORT_PREAMBLE, SHORT_SLOT_TIME, HT_CAPABILITIES, VHT_CAPABILITIES, HE_CAPABILITIES,
            EXTENDED_CAPABILITIES, WPS), List.of(), EnumSet.noneOf(FingerprintParameter.class));

    public record ExcludedField(FingerprintParameter parameter, String title, int position, int bits) {}

    private final String title;
    private final Set<FingerprintParameter> excluded;
    private final List<ExcludedField> excludedFields;
    private final Set<FingerprintParameter> noneIfZero;

    FingerprintResolution(String title,
                          Set<FingerprintParameter> excluded,
                          List<ExcludedField> excludedFields,
                          Set<FingerprintParameter> noneIfZero) {
        this.title = title;
        this.excluded = excluded;
        this.excludedFields = excludedFields;
        this.noneIfZero = noneIfZero;
    }

    public String title() {
        return title;
    }

    public Set<FingerprintParameter> excluded() {
        return excluded;
    }

    public List<ExcludedField> excludedFields() {
        return excludedFields;
    }

    public Set<FingerprintParameter> noneIfZero() {
        return noneIfZero;
    }

    // Null if the resolution leaves the parameter out.
    @Nullable
    public byte[] valueOf(FingerprintParameter parameter, byte[] value) {
        if (excluded.contains(parameter)) {
            return null;
        }

        byte[] remaining = value;
        for (ExcludedField field : excludedFields) {
            if (field.parameter() == parameter && field.position() < value.length) {
                if (remaining == value) {
                    remaining = value.clone();
                }

                remaining[field.position()] &= (byte) ~field.bits();
            }
        }

        if (noneIfZero.contains(parameter) && isZero(remaining)) {
            return new byte[0];
        }

        return remaining;
    }

    private static boolean isZero(byte[] value) {
        for (byte b : value) {
            if (b != 0) {
                return false;
            }
        }

        return true;
    }

    public static Optional<FingerprintResolution> ofName(String name) {
        return Arrays.stream(values()).filter(resolution -> resolution.name().equalsIgnoreCase(name)).findFirst();
    }

}
