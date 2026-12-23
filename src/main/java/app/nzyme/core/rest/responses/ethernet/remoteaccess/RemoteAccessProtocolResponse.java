package app.nzyme.core.rest.responses.ethernet.remoteaccess;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@AutoValue
public abstract class RemoteAccessProtocolResponse {

    @Schema(description = "Name of the protocol in the paths of this API.")
    @JsonProperty("id")
    public abstract String id();

    @JsonProperty("title")
    public abstract String title();

    @Schema(description = "TCP or UDP.")
    @JsonProperty("transport")
    public abstract String transport();

    @JsonProperty("fields")
    public abstract List<RemoteAccessFieldResponse> fields();

    public static RemoteAccessProtocolResponse create(String id, String title, String transport, List<RemoteAccessFieldResponse> fields) {
        return new AutoValue_RemoteAccessProtocolResponse(id, title, transport, fields);
    }

}
