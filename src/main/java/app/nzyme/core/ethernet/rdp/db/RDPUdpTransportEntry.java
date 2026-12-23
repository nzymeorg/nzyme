package app.nzyme.core.ethernet.rdp.db;

import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

@AutoValue
public abstract class RDPUdpTransportEntry {

    public abstract String udpSessionKey();
    @Nullable
    public abstract String tcpSessionKey();
    @Nullable
    public abstract String linkMethod();
    @Nullable
    public abstract String mode();
    public abstract String handshake();
    @Nullable
    public abstract Integer requestedVersion();
    @Nullable
    public abstract Integer version();
    public abstract int upstreamMtu();
    public abstract int downstreamMtu();
    @Nullable
    public abstract String correlationId();
    public abstract String clientAddress();
    public abstract int clientPort();
    public abstract String serverAddress();
    public abstract int serverPort();
    public abstract long bytesCount();
    public abstract DateTime establishedAt();
    @Nullable
    public abstract DateTime terminatedAt();
    public abstract DateTime mostRecentSegmentTime();
    public abstract long durationMs();

    public static RDPUdpTransportEntry create(String udpSessionKey, String tcpSessionKey, String linkMethod, String mode, String handshake, Integer requestedVersion, Integer version, int upstreamMtu, int downstreamMtu, String correlationId, String clientAddress, int clientPort, String serverAddress, int serverPort, long bytesCount, DateTime establishedAt, DateTime terminatedAt, DateTime mostRecentSegmentTime, long durationMs) {
        return new AutoValue_RDPUdpTransportEntry(udpSessionKey, tcpSessionKey, linkMethod, mode, handshake, requestedVersion, version, upstreamMtu, downstreamMtu, correlationId, clientAddress, clientPort, serverAddress, serverPort, bytesCount, establishedAt, terminatedAt, mostRecentSegmentTime, durationMs);
    }

}
