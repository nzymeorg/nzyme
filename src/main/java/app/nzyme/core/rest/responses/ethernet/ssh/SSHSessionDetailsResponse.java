package app.nzyme.core.rest.responses.ethernet.ssh;

import app.nzyme.core.rest.responses.ethernet.L4AddressResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.UUID;

@AutoValue
public abstract class SSHSessionDetailsResponse {

    @JsonProperty("tcp_session_key")
    public abstract String tcpSessionKey();

    @Nullable
    @JsonProperty("client")
    public abstract L4AddressResponse client();

    @Nullable
    @JsonProperty("server")
    public abstract L4AddressResponse server();

    @JsonProperty("client_version")
    public abstract SSHVersionResponse clientVersion();

    @JsonProperty("server_version")
    public abstract SSHVersionResponse serverVersion();

    @JsonProperty("negotiated_algorithms")
    public abstract SSHNegotiatedAlgorithmsResponse negotiatedAlgorithms();

    @Nullable
    @JsonProperty("host_key")
    @Schema(description = "The host key the server presented. Not set if the key exchange reply of the server was "
            + "not recorded.")
    public abstract SSHHostKeyResponse hostKey();

    @Nullable
    @JsonProperty("kex_group_bits")
    @Schema(description = "Size in bits of the prime of the finite field Diffie-Hellman group of the key exchange: "
            + "the group the server picked in a group exchange, or the group a method like "
            + "diffie-hellman-group14-sha256 names. Not set for other key exchange methods.")
    public abstract Integer kexGroupBits();

    @Nullable
    @JsonProperty("kex_dh_group")
    @Schema(description = "Name of the finite field Diffie-Hellman group of the key exchange if it is a well-known "
            + "one, like modp2048 (RFC 3526), modp2048s256 (RFC 5114) or ffdhe2048 (RFC 7919). Not set for a group "
            + "that is not known and for other key exchange methods.")
    public abstract String kexDhGroup();

    @Nullable
    @JsonProperty("client_algorithms")
    public abstract SSHAlgorithmsResponse clientAlgorithms();

    @Nullable
    @JsonProperty("server_algorithms")
    public abstract SSHAlgorithmsResponse serverAlgorithms();

    @JsonProperty("connection_status")
    public abstract String connectionStatus();

    @JsonProperty("tunneled_bytes")
    public abstract long tunneledBytes();

    @JsonProperty("established_at")
    public abstract DateTime establishedAt();

    @Nullable
    @JsonProperty("terminated_at")
    public abstract DateTime terminatedAt();

    @JsonProperty("most_recent_segment_time")
    public abstract DateTime mostRecentSegmentTime();

    @JsonProperty("duration_ms")
    public abstract long durationMs();

    public static SSHSessionDetailsResponse create(String tcpSessionKey, L4AddressResponse client, L4AddressResponse server, SSHVersionResponse clientVersion, SSHVersionResponse serverVersion, SSHNegotiatedAlgorithmsResponse negotiatedAlgorithms, SSHHostKeyResponse hostKey, Integer kexGroupBits, String kexDhGroup, SSHAlgorithmsResponse clientAlgorithms, SSHAlgorithmsResponse serverAlgorithms, String connectionStatus, long tunneledBytes, DateTime establishedAt, DateTime terminatedAt, DateTime mostRecentSegmentTime, long durationMs) {
        return builder()
                .tcpSessionKey(tcpSessionKey)
                .client(client)
                .server(server)
                .clientVersion(clientVersion)
                .serverVersion(serverVersion)
                .negotiatedAlgorithms(negotiatedAlgorithms)
                .hostKey(hostKey)
                .kexGroupBits(kexGroupBits)
                .kexDhGroup(kexDhGroup)
                .clientAlgorithms(clientAlgorithms)
                .serverAlgorithms(serverAlgorithms)
                .connectionStatus(connectionStatus)
                .tunneledBytes(tunneledBytes)
                .establishedAt(establishedAt)
                .terminatedAt(terminatedAt)
                .mostRecentSegmentTime(mostRecentSegmentTime)
                .durationMs(durationMs)
                .build();
    }

    public static Builder builder() {
        return new AutoValue_SSHSessionDetailsResponse.Builder();
    }

    @AutoValue.Builder
    public abstract static class Builder {
        public abstract Builder tcpSessionKey(String tcpSessionKey);

        public abstract Builder client(L4AddressResponse client);

        public abstract Builder server(L4AddressResponse server);

        public abstract Builder clientVersion(SSHVersionResponse clientVersion);

        public abstract Builder serverVersion(SSHVersionResponse serverVersion);

        public abstract Builder negotiatedAlgorithms(SSHNegotiatedAlgorithmsResponse negotiatedAlgorithms);

        public abstract Builder hostKey(SSHHostKeyResponse hostKey);

        public abstract Builder kexGroupBits(Integer kexGroupBits);

        public abstract Builder kexDhGroup(String kexDhGroup);

        public abstract Builder clientAlgorithms(SSHAlgorithmsResponse clientAlgorithms);

        public abstract Builder serverAlgorithms(SSHAlgorithmsResponse serverAlgorithms);

        public abstract Builder connectionStatus(String connectionStatus);

        public abstract Builder tunneledBytes(long tunneledBytes);

        public abstract Builder establishedAt(DateTime establishedAt);

        public abstract Builder terminatedAt(DateTime terminatedAt);

        public abstract Builder mostRecentSegmentTime(DateTime mostRecentSegmentTime);

        public abstract Builder durationMs(long durationMs);

        public abstract SSHSessionDetailsResponse build();
    }
}
