package app.nzyme.core.rest.responses.ethernet.rdp;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import java.util.List;

@AutoValue
public abstract class RDPSessionsListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("sessions")
    public abstract List<RDPSessionDetailsResponse> sessions();

    public static RDPSessionsListResponse create(long total, List<RDPSessionDetailsResponse> sessions) {
        return new AutoValue_RDPSessionsListResponse(total, sessions);
    }

}
