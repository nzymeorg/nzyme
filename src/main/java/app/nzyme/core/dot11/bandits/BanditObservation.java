package app.nzyme.core.dot11.bandits;

import jakarta.annotation.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Map;

public record BanditObservation(String bssid,
                                @Nullable String ouiVendor,
                                Collection<String> ssids,
                                Collection<String> fingerprintsHigh,
                                Collection<String> fingerprintsMedium,
                                Collection<String> fingerprintsLow,
                                Collection<String> tapDetections,
                                @Nullable String deviceId,
                                @Nullable String deviceName,
                                Map<String, String> details) {

    BanditObservation ofDevice(String deviceId, @Nullable String deviceName, Map<String, String> details) {
        return new BanditObservation(bssid, ouiVendor, ssids, fingerprintsHigh, fingerprintsMedium,
                fingerprintsLow, tapDetections, deviceId, deviceName, details);
    }

    Collection<String> values(BanditObservable observable) {
        return switch (observable) {
            case FINGERPRINT_HIGH -> fingerprintsHigh;
            case FINGERPRINT_MEDIUM -> fingerprintsMedium;
            case FINGERPRINT_LOW -> fingerprintsLow;
            case SSID -> ssids;
            case BSSID -> List.of(bssid);
            case OUI_VENDOR -> ouiVendor == null ? List.of() : List.of(ouiVendor);
            case TAP_DETECTION -> tapDetections;
        };
    }

}
