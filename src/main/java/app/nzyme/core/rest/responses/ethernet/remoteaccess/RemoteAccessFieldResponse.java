package app.nzyme.core.rest.responses.ethernet.remoteaccess;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.annotation.Nullable;

import java.util.List;

@AutoValue
public abstract class RemoteAccessFieldResponse {

    @Schema(description = "Name of the field in the attributes of a session, in filters and as sorting column.")
    @JsonProperty("name")
    public abstract String name();

    @JsonProperty("title")
    public abstract String title();

    @Schema(description = "TEXT, NUMBER, FLAG or ENUM.")
    @JsonProperty("type")
    public abstract String type();

    @Schema(description = "The values of an ENUM field.")
    @Nullable
    @JsonProperty("values")
    public abstract List<String> values();

    public static RemoteAccessFieldResponse create(String name, String title, String type, List<String> values) {
        return new AutoValue_RemoteAccessFieldResponse(name, title, type, values);
    }

}
