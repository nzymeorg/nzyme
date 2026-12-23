package app.nzyme.core.rest.resources.taps.reports.tables.vnc;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.List;

@AutoValue
public abstract class VncSessionReport {

    public abstract String clientVersion();
    public abstract String serverVersion();
    @Nullable
    public abstract List<String> securityTypesOffered();
    @Nullable
    public abstract String securityType();
    public abstract String authentication();
    @Nullable
    public abstract String failureReason();
    @Nullable
    public abstract String desktopName();
    @Nullable
    public abstract Integer framebufferWidth();
    @Nullable
    public abstract Integer framebufferHeight();
    @Nullable
    public abstract Boolean reverseConnection();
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
    public static VncSessionReport create(@JsonProperty("client_version") String clientVersion,
                                          @JsonProperty("server_version") String serverVersion,
                                          @JsonProperty("security_types_offered") List<String> securityTypesOffered,
                                          @JsonProperty("security_type") String securityType,
                                          @JsonProperty("authentication") String authentication,
                                          @JsonProperty("failure_reason") String failureReason,
                                          @JsonProperty("desktop_name") String desktopName,
                                          @JsonProperty("framebuffer_width") Integer framebufferWidth,
                                          @JsonProperty("framebuffer_height") Integer framebufferHeight,
                                          @JsonProperty("reverse_connection") Boolean reverseConnection,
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
        return new AutoValue_VncSessionReport(
                clientVersion,
                serverVersion,
                securityTypesOffered,
                securityType,
                authentication,
                failureReason,
                desktopName,
                framebufferWidth,
                framebufferHeight,
                reverseConnection,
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
