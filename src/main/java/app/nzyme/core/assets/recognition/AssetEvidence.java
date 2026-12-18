package app.nzyme.core.assets.recognition;

import app.nzyme.core.assets.recognition.definitions.Observable;
import app.nzyme.core.assets.routers.RouterEvidence;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.net.InetAddress;
import java.util.*;

public class AssetEvidence {

    public record Value(String value, String display, @Nullable DateTime lastSeen) { }

    private final String mac;
    private final DateTime assetLastSeen;
    private final Map<Observable, List<Value>> values = new EnumMap<>(Observable.class);
    private final List<InetAddress> addresses = new ArrayList<>();
    private final Set<UUID> segments = new HashSet<>();

    private long gatewaySessions = 0;
    private long nativeSessions = 0;
    private long forwardedSessions = 0;
    private long unclaimedAddresses = 0;

    public AssetEvidence(String mac, DateTime assetLastSeen) {
        this.mac = mac;
        this.assetLastSeen = assetLastSeen;
    }

    public void add(Observable observable, @Nullable String value, @Nullable DateTime lastSeen) {
        if (value == null || value.isEmpty()) {
            return;
        }

        values.computeIfAbsent(observable, k -> new ArrayList<>())
                .add(new Value(value.toLowerCase(Locale.ROOT), value, lastSeen));
    }

    public List<Value> values(Observable observable) {
        return values.getOrDefault(observable, List.of());
    }

    public boolean seenWithin(@Nullable DateTime lastSeen, int days) {
        return lastSeen == null || !lastSeen.isBefore(assetLastSeen.minusDays(days));
    }

    public String mac() {
        return mac;
    }

    public DateTime assetLastSeen() {
        return assetLastSeen;
    }

    public List<InetAddress> addresses() {
        return addresses;
    }

    public Set<UUID> segments() {
        return segments;
    }

    public void gatewaySessions(long count) {
        this.gatewaySessions += count;
    }

    public void nativeSessions(long count) {
        this.nativeSessions += count;
    }

    public void forwardedSessions(long count) {
        this.forwardedSessions += count;
    }

    public void unclaimedAddresses(long count) {
        this.unclaimedAddresses = count;
    }

    // What the connections under the MAC address of a device that forwards ask for and serve says nothing about
    // the device itself.
    public boolean forwards() {
        return new RouterEvidence(gatewaySessions, forwardedSessions, nativeSessions, unclaimedAddresses).forwards();
    }

}
