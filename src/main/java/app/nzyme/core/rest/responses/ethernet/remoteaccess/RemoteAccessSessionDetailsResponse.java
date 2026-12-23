package app.nzyme.core.rest.responses.ethernet.remoteaccess;

import app.nzyme.core.rest.responses.ethernet.L4AddressResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.Map;

@AutoValue
public abstract class RemoteAccessSessionDetailsResponse {

    @JsonProperty("session_key")
    public abstract String sessionKey();

    @JsonProperty("protocol")
    public abstract String protocol();

    @Nullable
    @JsonProperty("client")
    public abstract L4AddressResponse client();

    @Nullable
    @JsonProperty("server")
    public abstract L4AddressResponse server();

    @Schema(description = "What was read from the session, by the name of the field of the protocol. A field "
            + "that was not read is not included. Text fields are strings, number fields are integers and flag "
            + "fields are booleans.")
    @JsonProperty("attributes")
    public abstract Map<String, Object> attributes();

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

    public static RemoteAccessSessionDetailsResponse create(String sessionKey, String protocol, L4AddressResponse client, L4AddressResponse server, Map<String, Object> attributes, String connectionStatus, long bytesCount, DateTime establishedAt, DateTime terminatedAt, DateTime mostRecentSegmentTime, long durationMs) {
        return new AutoValue_RemoteAccessSessionDetailsResponse(sessionKey, protocol, client, server, attributes, connectionStatus, bytesCount, establishedAt, terminatedAt, mostRecentSegmentTime, durationMs);
    }

}
