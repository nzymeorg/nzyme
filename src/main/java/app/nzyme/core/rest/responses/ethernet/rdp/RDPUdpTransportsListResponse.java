package app.nzyme.core.rest.responses.ethernet.rdp;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import java.util.List;

@AutoValue
public abstract class RDPUdpTransportsListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("transports")
    public abstract List<RDPUdpTransportResponse> transports();

    public static RDPUdpTransportsListResponse create(long total, List<RDPUdpTransportResponse> transports) {
        return new AutoValue_RDPUdpTransportsListResponse(total, transports);
    }

}
