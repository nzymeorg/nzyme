package app.nzyme.core.rest.resources.taps.reports.tables.rdp;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

@AutoValue
public abstract class RdpUdpTransportReport {

    @Nullable
    public abstract String mode();
    @Nullable
    public abstract String handshake();
    @Nullable
    public abstract Integer requestedVersion();
    @Nullable
    public abstract Integer version();
    public abstract int upstreamMtu();
    public abstract int downstreamMtu();
    @Nullable
    public abstract String correlationId();
    @Nullable
    public abstract String connectionStatus();
    public abstract long bytesCount();
    @Nullable
    public abstract String sourceMac();
    @Nullable
    public abstract String destinationMac();
    @Nullable
    public abstract String sourceAddress();
    public abstract int sourcePort();
    @Nullable
    public abstract String destinationAddress();
    public abstract int destinationPort();
    @Nullable
    public abstract DateTime establishedAt();
    @Nullable
    public abstract DateTime terminatedAt();
    @Nullable
    public abstract DateTime mostRecentSegmentTime();

    @JsonCreator
    public static RdpUdpTransportReport create(@JsonProperty("mode") String mode,
                                               @JsonProperty("handshake") String handshake,
                                               @JsonProperty("requested_version") Integer requestedVersion,
                                               @JsonProperty("version") Integer version,
                                               @JsonProperty("upstream_mtu") int upstreamMtu,
                                               @JsonProperty("downstream_mtu") int downstreamMtu,
                                               @JsonProperty("correlation_id") String correlationId,
                                               @JsonProperty("connection_status") String connectionStatus,
                                               @JsonProperty("bytes_count") long bytesCount,
                                               @JsonProperty("source_mac") String sourceMac,
                                               @JsonProperty("destination_mac") String destinationMac,
                                               @JsonProperty("source_address") String sourceAddress,
                                               @JsonProperty("source_port") int sourcePort,
                                               @JsonProperty("destination_address") String destinationAddress,
                                               @JsonProperty("destination_port") int destinationPort,
                                               @JsonProperty("established_at") DateTime establishedAt,
                                               @JsonProperty("terminated_at") DateTime terminatedAt,
                                               @JsonProperty("most_recent_segment_time") DateTime mostRecentSegmentTime) {
        return new AutoValue_RdpUdpTransportReport(
                mode,
                handshake,
                requestedVersion,
                version,
                upstreamMtu,
                downstreamMtu,
                correlationId,
                connectionStatus,
                bytesCount,
                sourceMac,
                destinationMac,
                sourceAddress,
                sourcePort,
                destinationAddress,
                destinationPort,
                establishedAt,
                terminatedAt,
                mostRecentSegmentTime
        );
    }

}
