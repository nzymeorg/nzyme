package app.nzyme.core.dot11.bandits;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Optional;

import static app.nzyme.core.dot11.bandits.BanditMatchType.*;

public enum BanditObservable {

    FINGERPRINT_HIGH("fingerprint_high", "Fingerprint at high resolution", List.of(EQUALS), null),
    FINGERPRINT_MEDIUM("fingerprint_medium", "Fingerprint at medium resolution", List.of(EQUALS), null),
    FINGERPRINT_LOW("fingerprint_low", "Fingerprint at low resolution", List.of(EQUALS), null),
    SSID("ssid", "SSID", List.of(EQUALS, PREFIX, SUFFIX, CONTAINS, GLOB, REGEX), null),
    BSSID("bssid", "BSSID", List.of(EQUALS, PREFIX, SUFFIX, GLOB, REGEX), null),
    OUI_VENDOR("oui_vendor", "Hardware vendor", List.of(EQUALS, PREFIX, SUFFIX, CONTAINS, GLOB, REGEX), null),
    TAP_DETECTION("tap_detection", "Detection by the tap", List.of(EQUALS), List.of("pwnagotchi"));

    private final String key;
    private final String title;
    private final List<BanditMatchType> matchTypes;
    @Nullable
    private final List<String> fixedValues;

    BanditObservable(String key, String title, List<BanditMatchType> matchTypes, @Nullable List<String> fixedValues) {
        this.key = key;
        this.title = title;
        this.matchTypes = matchTypes;
        this.fixedValues = fixedValues;
    }

    @JsonValue
    public String key() {
        return key;
    }

    public String title() {
        return title;
    }

    public List<BanditMatchType> matchTypes() {
        return matchTypes;
    }

    @Nullable
    public List<String> fixedValues() {
        return fixedValues;
    }

    public boolean isFingerprint() {
        return this == FINGERPRINT_HIGH || this == FINGERPRINT_MEDIUM || this == FINGERPRINT_LOW;
    }

    public static Optional<BanditObservable> ofKey(@Nullable String key) {
        if (key != null) {
            for (BanditObservable observable : values()) {
                if (observable.key.equalsIgnoreCase(key.trim())) {
                    return Optional.of(observable);
                }
            }
        }

        return Optional.empty();
    }

    @JsonCreator
    static BanditObservable fromJson(String key) {
        return ofKey(key).orElseThrow(() -> new IllegalArgumentException("Unknown observable [" + key + "]."));
    }

}
