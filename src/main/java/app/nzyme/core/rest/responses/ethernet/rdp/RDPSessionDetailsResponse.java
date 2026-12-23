package app.nzyme.core.rest.responses.ethernet.rdp;

import app.nzyme.core.rest.responses.ethernet.L4AddressResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class RDPSessionDetailsResponse {

    @JsonProperty("tcp_session_key")
    public abstract String tcpSessionKey();

    @Nullable
    @JsonProperty("client")
    public abstract L4AddressResponse client();

    @Nullable
    @JsonProperty("server")
    public abstract L4AddressResponse server();

    @Nullable
    @JsonProperty("cookie")
    public abstract String cookie();

    @Nullable
    @JsonProperty("routing_token")
    public abstract String routingToken();

    @JsonProperty("requested_protocols")
    public abstract List<String> requestedProtocols();

    @JsonProperty("client_flags")
    public abstract List<String> clientFlags();

    @JsonProperty("negotiation")
    public abstract String negotiation();

    @Nullable
    @JsonProperty("security_protocol")
    public abstract String securityProtocol();

    @Nullable
    @JsonProperty("negotiation_failure")
    public abstract String negotiationFailure();

    @Nullable
    @JsonProperty("client_name")
    public abstract String clientName();

    @Nullable
    @JsonProperty("client_build")
    public abstract Long clientBuild();

    @Nullable
    @JsonProperty("keyboard_layout")
    public abstract Long keyboardLayout();

    @Nullable
    @JsonProperty("desktop_width")
    public abstract Integer desktopWidth();

    @Nullable
    @JsonProperty("desktop_height")
    public abstract Integer desktopHeight();

    @Nullable
    @JsonProperty("correlation_id")
    public abstract String correlationId();

    @Nullable
    @JsonProperty("udp_transport")
    public abstract String udpTransport();

    @JsonProperty("udp_bytes_count")
    public abstract long udpBytesCount();

    @JsonProperty("connection_status")
    public abstract String connectionStatus();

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

    public static RDPSessionDetailsResponse create(String tcpSessionKey, L4AddressResponse client, L4AddressResponse server, String cookie, String routingToken, List<String> requestedProtocols, List<String> clientFlags, String negotiation, String securityProtocol, String negotiationFailure, String clientName, Long clientBuild, Long keyboardLayout, Integer desktopWidth, Integer desktopHeight, String correlationId, String udpTransport, long udpBytesCount, String connectionStatus, long bytesCount, DateTime establishedAt, DateTime terminatedAt, DateTime mostRecentSegmentTime, long durationMs) {
        return new AutoValue_RDPSessionDetailsResponse(tcpSessionKey, client, server, cookie, routingToken, requestedProtocols, clientFlags, negotiation, securityProtocol, negotiationFailure, clientName, clientBuild, keyboardLayout, desktopWidth, desktopHeight, correlationId, udpTransport, udpBytesCount, connectionStatus, bytesCount, establishedAt, terminatedAt, mostRecentSegmentTime, durationMs);
    }

}
