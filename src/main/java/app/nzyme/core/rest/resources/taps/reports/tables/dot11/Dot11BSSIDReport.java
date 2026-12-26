package app.nzyme.core.rest.resources.taps.reports.tables.dot11;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Map;

@AutoValue
public abstract class Dot11BSSIDReport {

    public abstract Map<String, Dot11AdvertisedNetworkReport> advertisedNetworks();
    public abstract Map<String, Dot11ClientStatisticsReport> clients();
    public abstract long hiddenSSIDFrames();
    @Nullable
    public abstract Dot11AdvertisedNetworkReport hiddenNetwork();
    public abstract Dot11SignalStrengthReport signalStrength();
    public abstract List<String> fingerprints();
    @Nullable
    public abstract List<Integer> fingerprintFrameTypes();
    public abstract Map<Integer, Long> declaredFrequencies();
    @Nullable
    public abstract Integer recentSSIDs();
    @Nullable
    public abstract Long droppedSSIDFrames();
    @Nullable
    public abstract List<Dot11BSSIDSenderReport> senders();

    @JsonCreator
    public static Dot11BSSIDReport create(@JsonProperty("advertised_networks") Map<String, Dot11AdvertisedNetworkReport> advertisedNetworks,
                                          @JsonProperty("clients") Map<String, Dot11ClientStatisticsReport> clients,
                                          @JsonProperty("hidden_ssid_frames") long hiddenSSIDFrames,
                                          @JsonProperty("hidden_network") @Nullable Dot11AdvertisedNetworkReport hiddenNetwork,
                                          @JsonProperty("signal_strength") Dot11SignalStrengthReport signalStrength,
                                          @JsonProperty("fingerprints") List<String> fingerprints,
                                          @JsonProperty("fingerprint_frame_types") @Nullable List<Integer> fingerprintFrameTypes,
                                          @JsonProperty("declared_frequencies") Map<Integer, Long> declaredFrequencies,
                                          @JsonProperty("recent_ssids") @Nullable Integer recentSSIDs,
                                          @JsonProperty("dropped_ssid_frames") @Nullable Long droppedSSIDFrames,
                                          @JsonProperty("senders") @Nullable List<Dot11BSSIDSenderReport> senders) {
        return builder()
                .advertisedNetworks(advertisedNetworks)
                .clients(clients)
                .hiddenSSIDFrames(hiddenSSIDFrames)
                .hiddenNetwork(hiddenNetwork)
                .signalStrength(signalStrength)
                .fingerprints(fingerprints)
                .fingerprintFrameTypes(fingerprintFrameTypes)
                .declaredFrequencies(declaredFrequencies)
                .recentSSIDs(recentSSIDs)
                .droppedSSIDFrames(droppedSSIDFrames)
                .senders(senders)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_Dot11BSSIDReport.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder advertisedNetworks(Map<String, Dot11AdvertisedNetworkReport> advertisedNetworks);

        public abstract Builder clients(Map<String, Dot11ClientStatisticsReport> clients);

        public abstract Builder hiddenSSIDFrames(long hiddenSSIDFrames);

        public abstract Builder hiddenNetwork(@Nullable Dot11AdvertisedNetworkReport hiddenNetwork);

        public abstract Builder signalStrength(Dot11SignalStrengthReport signalStrength);

        public abstract Builder fingerprints(List<String> fingerprints);

        public abstract Builder fingerprintFrameTypes(@Nullable List<Integer> fingerprintFrameTypes);

        public abstract Builder declaredFrequencies(Map<Integer, Long> declaredFrequencies);
        public abstract Builder recentSSIDs(@Nullable Integer recentSSIDs);
        public abstract Builder droppedSSIDFrames(@Nullable Long droppedSSIDFrames);
        public abstract Builder senders(@Nullable List<Dot11BSSIDSenderReport> senders);

        public abstract Dot11BSSIDReport build();
    }
}
