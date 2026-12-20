package app.nzyme.core.rest.responses.dot11;

import app.nzyme.core.dot11.db.BSSIDClientDetails;
import app.nzyme.core.rest.responses.shared.TapBasedSignalStrengthResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class SSIDDetailsResponse {

    @JsonProperty("bssid")
    public abstract Dot11MacAddressResponse bssid();

    @JsonProperty("ssid")
    public abstract String ssid();

    @JsonProperty("frequencies")
    public abstract List<Integer> frequencies();

    @JsonProperty("channels")
    public abstract List<Integer> channels();

    @JsonProperty("signal_strength_average")
    public abstract float signalStrengthAverage();

    @JsonProperty("total_frames")
    public abstract long totalFrames();

    @JsonProperty("total_bytes")
    public abstract long totalBytes();

    @JsonProperty("security_protocols")
    public abstract List<String> securityProtocols();

    @JsonProperty("fingerprints")
    public abstract List<String> fingerprints();

    @Schema(description = "Clients of the BSSID in the time range. Holds the clients seen last if more than access_point_clients_limit were recorded.")
    @JsonProperty("access_point_clients")
    public abstract List<BSSIDClientDetails> accessPointClients();

    @Schema(description = "Number of all clients of the BSSID in the time range.")
    @JsonProperty("access_point_clients_total")
    public abstract long accessPointClientsTotal();

    @Schema(description = "Largest number of clients that access_point_clients holds.")
    @JsonProperty("access_point_clients_limit")
    public abstract int accessPointClientsLimit();

    @JsonProperty("rates")
    public abstract List<Double> rates();

    @JsonProperty("infrastructure_types")
    public abstract List<String> infrastructureTypes();

    @JsonProperty("security_suites")
    public abstract List<SecuritySuitesResponse> securitySuites();

    @JsonProperty("is_wps")
    public abstract List<Boolean> isWps();

    @JsonProperty("signal_strength")
    public abstract List<TapBasedSignalStrengthResponse> signalStrength();

    @JsonProperty("last_seen")
    public abstract DateTime lastSeen();

    @JsonProperty("country_codes")
    public abstract List<SSIDCountryCodeResponse> countryCodes();

    public static SSIDDetailsResponse create(Dot11MacAddressResponse bssid, String ssid, List<Integer> frequencies, List<Integer> channels, float signalStrengthAverage, long totalFrames, long totalBytes, List<String> securityProtocols, List<String> fingerprints, List<BSSIDClientDetails> accessPointClients, long accessPointClientsTotal, int accessPointClientsLimit, List<Double> rates, List<String> infrastructureTypes, List<SecuritySuitesResponse> securitySuites, List<Boolean> isWps, List<TapBasedSignalStrengthResponse> signalStrength, DateTime lastSeen, List<SSIDCountryCodeResponse> countryCodes) {
        return builder()
                .bssid(bssid)
                .ssid(ssid)
                .frequencies(frequencies)
                .channels(channels)
                .signalStrengthAverage(signalStrengthAverage)
                .totalFrames(totalFrames)
                .totalBytes(totalBytes)
                .securityProtocols(securityProtocols)
                .fingerprints(fingerprints)
                .accessPointClients(accessPointClients)
                .accessPointClientsTotal(accessPointClientsTotal)
                .accessPointClientsLimit(accessPointClientsLimit)
                .rates(rates)
                .infrastructureTypes(infrastructureTypes)
                .securitySuites(securitySuites)
                .isWps(isWps)
                .signalStrength(signalStrength)
                .lastSeen(lastSeen)
                .countryCodes(countryCodes)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_SSIDDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder bssid(Dot11MacAddressResponse bssid);

        public abstract Builder ssid(String ssid);

        public abstract Builder frequencies(List<Integer> frequencies);

        public abstract Builder channels(List<Integer> channels);

        public abstract Builder signalStrengthAverage(float signalStrengthAverage);

        public abstract Builder totalFrames(long totalFrames);

        public abstract Builder totalBytes(long totalBytes);

        public abstract Builder securityProtocols(List<String> securityProtocols);

        public abstract Builder fingerprints(List<String> fingerprints);

        public abstract Builder accessPointClients(List<BSSIDClientDetails> accessPointClients);

        public abstract Builder accessPointClientsTotal(long accessPointClientsTotal);

        public abstract Builder accessPointClientsLimit(int accessPointClientsLimit);

        public abstract Builder rates(List<Double> rates);

        public abstract Builder infrastructureTypes(List<String> infrastructureTypes);

        public abstract Builder securitySuites(List<SecuritySuitesResponse> securitySuites);

        public abstract Builder isWps(List<Boolean> isWps);

        public abstract Builder signalStrength(List<TapBasedSignalStrengthResponse> signalStrength);

        public abstract Builder lastSeen(DateTime lastSeen);

        public abstract Builder countryCodes(List<SSIDCountryCodeResponse> countryCodes);

        public abstract SSIDDetailsResponse build();
    }
}
