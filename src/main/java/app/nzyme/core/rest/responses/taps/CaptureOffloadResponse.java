package app.nzyme.core.rest.responses.taps;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

@AutoValue
public abstract class CaptureOffloadResponse {

    @JsonProperty("interface_name")
    public abstract String interfaceName();

    @JsonProperty("feature")
    public abstract String feature();

    public static CaptureOffloadResponse create(String interfaceName, String feature) {
        return new AutoValue_CaptureOffloadResponse(interfaceName, feature);
    }

}
