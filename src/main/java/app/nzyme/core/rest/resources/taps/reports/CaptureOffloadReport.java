package app.nzyme.core.rest.resources.taps.reports;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

@AutoValue
public abstract class CaptureOffloadReport {

    public abstract String interfaceName();
    public abstract String feature();

    @JsonCreator
    public static CaptureOffloadReport create(@JsonProperty("interface") String interfaceName,
                                              @JsonProperty("feature") String feature) {
        return new AutoValue_CaptureOffloadReport(interfaceName, feature);
    }

}
