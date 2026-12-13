package app.nzyme.core.dot11.fingerprints;

import java.util.Arrays;
import java.util.Optional;

// The order is the order the parameters are hashed in. The tap hashes in the same one.
public enum FingerprintParameter {

    INFRASTRUCTURE_TYPE("infrastructure_type", "Infrastructure Type", 1),
    PRIVACY("privacy", "Privacy", 1),
    SHORT_PREAMBLE("short_preamble", "Short Preamble", 1),
    PBCC("pbcc", "PBCC", 1),
    CHANNEL_AGILITY("channel_agility", "Channel Agility", 1),
    SHORT_SLOT_TIME("short_slot_time", "Short Slot Time", 1),
    DSSS_OFDM("dsss_ofdm", "DSSS-OFDM", 1),
    SUPPORTED_RATES("supported_rates", "Supported Rates", 255),
    EXTENDED_SUPPORTED_RATES("extended_supported_rates", "Extended Supported Rates", 255),
    HT_CAPABILITIES("ht_capabilities", "HT Capabilities", 255),
    VHT_CAPABILITIES("vht_capabilities", "VHT Capabilities", 255),
    HE_CAPABILITIES("he_capabilities", "HE Capabilities", 255),
    EXTENDED_CAPABILITIES("extended_capabilities", "Extended Capabilities", 255),
    WPS("wps", "WPS", 1),
    SECURITY("security", "Security", FingerprintParameters.MAX_SIZE);

    private final String id;
    private final String title;
    private final int maxLength;

    FingerprintParameter(String id, String title, int maxLength) {
        this.id = id;
        this.title = title;
        this.maxLength = maxLength;
    }

    public String id() {
        return id;
    }

    public String title() {
        return title;
    }

    public int maxLength() {
        return maxLength;
    }

    public boolean isFlag() {
        return maxLength == 1 && this != INFRASTRUCTURE_TYPE;
    }

    public static Optional<FingerprintParameter> ofId(String id) {
        return Arrays.stream(values()).filter(parameter -> parameter.id.equals(id)).findFirst();
    }

}
