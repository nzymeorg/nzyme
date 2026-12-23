package app.nzyme.core.rest.resources.taps.reports.tables.rdp;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class RdpSessionReport {

    @Nullable
    public abstract String cookie();
    @Nullable
    public abstract String routingToken();
    @Nullable
    public abstract List<String> requestedProtocols();
    @Nullable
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
    public abstract String connectionStatus();
    public abstract long bytesCount();
    @Nullable
    public abstract String sourceMac();
    @Nullable
    public abstract String destinationMac();
    public abstract String sourceAddress();
    public abstract int sourcePort();
    public abstract String destinationAddress();
    public abstract int destinationPort();
    public abstract DateTime establishedAt();
    @Nullable
    public abstract DateTime terminatedAt();
    public abstract DateTime mostRecentSegmentTime();

    @JsonCreator
    public static RdpSessionReport create(@JsonProperty("cookie") String cookie,
                                          @JsonProperty("routing_token") String routingToken,
                                          @JsonProperty("requested_protocols") List<String> requestedProtocols,
                                          @JsonProperty("client_flags") List<String> clientFlags,
                                          @JsonProperty("negotiation") String negotiation,
                                          @JsonProperty("security_protocol") String securityProtocol,
                                          @JsonProperty("negotiation_failure") String negotiationFailure,
                                          @JsonProperty("client_name") String clientName,
                                          @JsonProperty("client_build") Long clientBuild,
                                          @JsonProperty("keyboard_layout") Long keyboardLayout,
                                          @JsonProperty("desktop_width") Integer desktopWidth,
                                          @JsonProperty("desktop_height") Integer desktopHeight,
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
        return new AutoValue_RdpSessionReport(
                cookie,
                routingToken,
                requestedProtocols,
                clientFlags,
                negotiation,
                securityProtocol,
                negotiationFailure,
                clientName,
                clientBuild,
                keyboardLayout,
                desktopWidth,
                desktopHeight,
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
