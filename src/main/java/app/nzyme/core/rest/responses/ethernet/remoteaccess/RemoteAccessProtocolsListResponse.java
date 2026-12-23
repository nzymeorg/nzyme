package app.nzyme.core.rest.responses.ethernet.remoteaccess;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import java.util.List;

@AutoValue
public abstract class RemoteAccessProtocolsListResponse {

    @JsonProperty("protocols")
    public abstract List<RemoteAccessProtocolResponse> protocols();

    public static RemoteAccessProtocolsListResponse create(List<RemoteAccessProtocolResponse> protocols) {
        return new AutoValue_RemoteAccessProtocolsListResponse(protocols);
    }

}
