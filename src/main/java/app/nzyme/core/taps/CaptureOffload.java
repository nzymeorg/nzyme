package app.nzyme.core.taps;

import com.fasterxml.jackson.annotation.JsonProperty;

public record CaptureOffload(@JsonProperty("interface") String interfaceName,
                             @JsonProperty("feature") String feature) { }
