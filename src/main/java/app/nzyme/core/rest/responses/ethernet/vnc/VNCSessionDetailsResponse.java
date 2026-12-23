package app.nzyme.core.rest.responses.ethernet.vnc;

import app.nzyme.core.rest.responses.ethernet.L4AddressResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class VNCSessionDetailsResponse {

    @JsonProperty("tcp_session_key")
    public abstract String tcpSessionKey();

    @Nullable
    @JsonProperty("client")
    public abstract L4AddressResponse client();

    @Nullable
    @JsonProperty("server")
    public abstract L4AddressResponse server();

    @JsonProperty("client_version")
    public abstract String clientVersion();

    @JsonProperty("server_version")
    public abstract String serverVersion();

    @JsonProperty("security_types_offered")
    public abstract List<String> securityTypesOffered();

    @Nullable
    @JsonProperty("security_type")
    public abstract String securityType();

    @JsonProperty("authentication")
    public abstract String authentication();

    @Nullable
    @JsonProperty("failure_reason")
    public abstract String failureReason();

    @Nullable
    @JsonProperty("desktop_name")
    public abstract String desktopName();

    @Nullable
    @JsonProperty("framebuffer_width")
    public abstract Integer framebufferWidth();

    @Nullable
    @JsonProperty("framebuffer_height")
    public abstract Integer framebufferHeight();

    @JsonProperty("reverse_connection")
    public abstract boolean reverseConnection();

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

    public static VNCSessionDetailsResponse create(String tcpSessionKey, L4AddressResponse client, L4AddressResponse server, String clientVersion, String serverVersion, List<String> securityTypesOffered, String securityType, String authentication, String failureReason, String desktopName, Integer framebufferWidth, Integer framebufferHeight, boolean reverseConnection, String connectionStatus, long bytesCount, DateTime establishedAt, DateTime terminatedAt, DateTime mostRecentSegmentTime, long durationMs) {
        return new AutoValue_VNCSessionDetailsResponse(tcpSessionKey, client, server, clientVersion, serverVersion, securityTypesOffered, securityType, authentication, failureReason, desktopName, framebufferWidth, framebufferHeight, reverseConnection, connectionStatus, bytesCount, establishedAt, terminatedAt, mostRecentSegmentTime, durationMs);
    }

}
