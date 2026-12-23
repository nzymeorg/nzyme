package app.nzyme.core.ethernet.rdp.db;

import app.nzyme.core.ethernet.l4.db.L4AddressData;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class RDPSessionEntry {

    public abstract String tcpSessionKey();
    @Nullable
    public abstract L4AddressData client();
    @Nullable
    public abstract L4AddressData server();
    @Nullable
    public abstract String cookie();
    @Nullable
    public abstract String routingToken();
    public abstract List<String> requestedProtocols();
    public abstract List<String> clientFlags();
    public abstract String negotiation();
    @Nullable
    public abstract String securityProtocol();
    @Nullable
    public abstract String negotiationFailure();
    @Nullable
    public abstract String clientName();
    @Nullable
    public abstract Long clientBuild();
    @Nullable
    public abstract Long keyboardLayout();
    @Nullable
    public abstract Integer desktopWidth();
    @Nullable
    public abstract Integer desktopHeight();
    @Nullable
    public abstract String correlationId();
    @Nullable
    public abstract String udpTransport();
    public abstract long udpBytesCount();
    public abstract String connectionStatus();
    public abstract long bytesCount();
    public abstract DateTime establishedAt();
    @Nullable
    public abstract DateTime terminatedAt();
    public abstract DateTime mostRecentSegmentTime();
    public abstract long durationMs();

    public static RDPSessionEntry create(String tcpSessionKey, L4AddressData client, L4AddressData server, String cookie, String routingToken, List<String> requestedProtocols, List<String> clientFlags, String negotiation, String securityProtocol, String negotiationFailure, String clientName, Long clientBuild, Long keyboardLayout, Integer desktopWidth, Integer desktopHeight, String correlationId, String udpTransport, long udpBytesCount, String connectionStatus, long bytesCount, DateTime establishedAt, DateTime terminatedAt, DateTime mostRecentSegmentTime, long durationMs) {
        return new AutoValue_RDPSessionEntry(tcpSessionKey, client, server, cookie, routingToken, requestedProtocols, clientFlags, negotiation, securityProtocol, negotiationFailure, clientName, clientBuild, keyboardLayout, desktopWidth, desktopHeight, correlationId, udpTransport, udpBytesCount, connectionStatus, bytesCount, establishedAt, terminatedAt, mostRecentSegmentTime, durationMs);
    }

}
