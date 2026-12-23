package app.nzyme.core.rest.responses.ethernet.remoteaccess;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import java.util.List;

@AutoValue
public abstract class RemoteAccessSessionsListResponse {

    @JsonProperty("total")
    public abstract long total();

    @JsonProperty("sessions")
    public abstract List<RemoteAccessSessionDetailsResponse> sessions();

    public static RemoteAccessSessionsListResponse create(long total, List<RemoteAccessSessionDetailsResponse> sessions) {
        return new AutoValue_RemoteAccessSessionsListResponse(total, sessions);
    }

}
