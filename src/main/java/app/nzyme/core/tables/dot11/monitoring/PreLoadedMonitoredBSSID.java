package app.nzyme.core.tables.dot11.monitoring;

import app.nzyme.core.dot11.fingerprints.FingerprintResolution;
import app.nzyme.core.dot11.fingerprints.Fingerprints;
import com.google.auto.value.AutoValue;

import java.util.List;

@AutoValue
public abstract class PreLoadedMonitoredBSSID {

    public abstract String bssid();

    // More than one if two requests at the same time stored the BSSID twice.
    public abstract List<Long> ids();

    public abstract FingerprintResolution fingerprintResolution();
    public abstract List<Fingerprints.ExpectedFingerprint> fingerprints();

    public static PreLoadedMonitoredBSSID create(String bssid, List<Long> ids, FingerprintResolution fingerprintResolution, List<Fingerprints.ExpectedFingerprint> fingerprints) {
        return builder()
                .bssid(bssid)
                .ids(ids)
                .fingerprintResolution(fingerprintResolution)
                .fingerprints(fingerprints)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_PreLoadedMonitoredBSSID.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder bssid(String bssid);

        public abstract Builder ids(List<Long> ids);

        public abstract Builder fingerprintResolution(FingerprintResolution fingerprintResolution);

        public abstract Builder fingerprints(List<Fingerprints.ExpectedFingerprint> fingerprints);

        public abstract PreLoadedMonitoredBSSID build();
    }

}
