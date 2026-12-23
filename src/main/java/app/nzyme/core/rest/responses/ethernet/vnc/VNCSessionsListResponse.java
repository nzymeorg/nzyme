package app.nzyme.core.rest.responses.ethernet.vnc;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import java.util.List;

@AutoValue
public abstract class VNCSessionsListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("sessions")
    public abstract List<VNCSessionDetailsResponse> sessions();

    public static VNCSessionsListResponse create(long total, List<VNCSessionDetailsResponse> sessions) {
        return new AutoValue_VNCSessionsListResponse(total, sessions);
    }

}
