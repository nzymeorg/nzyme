package app.nzyme.core.rest.resources.taps.reports.tables.rdp;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

import java.util.List;

@AutoValue
public abstract class RdpSessionsReport {

    @Nullable
    public abstract List<RdpSessionReport> sessions();
    @Nullable
    public abstract List<RdpUdpTransportReport> udpTransports();

    @JsonCreator
    public static RdpSessionsReport create(@JsonProperty("sessions") List<RdpSessionReport> sessions,
                                           @JsonProperty("udp_transports") List<RdpUdpTransportReport> udpTransports) {
        return new AutoValue_RdpSessionsReport(sessions, udpTransports);
    }

}
