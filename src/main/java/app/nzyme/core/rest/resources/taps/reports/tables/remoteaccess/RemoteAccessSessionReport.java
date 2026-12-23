package app.nzyme.core.rest.resources.taps.reports.tables.remoteaccess;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.Map;

@AutoValue
public abstract class RemoteAccessSessionReport {

    @Nullable
    public abstract String protocol();
    @Nullable
    public abstract String transport();
    @Nullable
    public abstract Map<String, Object> attributes();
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
    public static RemoteAccessSessionReport create(@JsonProperty("protocol") String protocol,
                                                   @JsonProperty("transport") String transport,
                                                   @JsonProperty("attributes") Map<String, Object> attributes,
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
        return new AutoValue_RemoteAccessSessionReport(
                protocol,
                transport,
                attributes,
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
