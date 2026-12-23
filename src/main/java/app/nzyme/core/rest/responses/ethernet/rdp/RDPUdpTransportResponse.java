package app.nzyme.core.rest.responses.ethernet.rdp;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

@AutoValue
public abstract class RDPUdpTransportResponse {

    @Schema(description = "Session key of the UDP conversation the transport started in.")
    @JsonProperty("udp_session_key")
    public abstract String udpSessionKey();

    @Nullable
    @Schema(description = "Session key of the RDP session the transport belongs to, if a tap recorded one.")
    @JsonProperty("tcp_session_key")
    public abstract String tcpSessionKey();

    @Nullable
    @Schema(description = "How the RDP session was found: CorrelationId when the client sent the same correlation "
            + "identifier in both, Addresses when only the addresses and the time tie them together.")
    @JsonProperty("link_method")
    public abstract String linkMethod();

    @Nullable
    @Schema(description = "Reliable or Lossy. Missing when the request of the client was not captured.")
    @JsonProperty("mode")
    public abstract String mode();

    @Schema(description = "Completed, Unanswered when the server never answered the request of the client, or "
            + "NotObserved when only the answer of the server was captured.")
    @JsonProperty("handshake")
    public abstract String handshake();

    @Nullable
    @Schema(description = "Highest protocol version the client offered.")
    @JsonProperty("requested_version")
    public abstract Integer requestedVersion();

    @Nullable
    @Schema(description = "Protocol version in use, as the server answered.")
    @JsonProperty("version")
    public abstract Integer version();

    @JsonProperty("upstream_mtu")
    public abstract int upstreamMtu();

    @JsonProperty("downstream_mtu")
    public abstract int downstreamMtu();

    @Nullable
    @JsonProperty("correlation_id")
    public abstract String correlationId();

    @JsonProperty("client_address")
    public abstract String clientAddress();

    @JsonProperty("client_port")
    public abstract int clientPort();

    @JsonProperty("server_address")
    public abstract String serverAddress();

    @JsonProperty("server_port")
    public abstract int serverPort();

    @Schema(description = "Bytes of all datagrams of the transport, in both directions.")
    @JsonProperty("bytes_count")
    public abstract long bytesCount();

    @JsonProperty("established_at")
    public abstract DateTime establishedAt();

    @Nullable
    @JsonProperty("terminated_at")
    public abstract DateTime terminatedAt();

    @JsonProperty("most_recent_segment_time")
    public abstract DateTime mostRecentSegmentTime();

    @JsonProperty("duration_ms")
    public abstract long durationMs();

    public static RDPUdpTransportResponse create(String udpSessionKey, String tcpSessionKey, String linkMethod, String mode, String handshake, Integer requestedVersion, Integer version, int upstreamMtu, int downstreamMtu, String correlationId, String clientAddress, int clientPort, String serverAddress, int serverPort, long bytesCount, DateTime establishedAt, DateTime terminatedAt, DateTime mostRecentSegmentTime, long durationMs) {
        return new AutoValue_RDPUdpTransportResponse(udpSessionKey, tcpSessionKey, linkMethod, mode, handshake, requestedVersion, version, upstreamMtu, downstreamMtu, correlationId, clientAddress, clientPort, serverAddress, serverPort, bytesCount, establishedAt, terminatedAt, mostRecentSegmentTime, durationMs);
    }

}
