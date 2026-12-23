package app.nzyme.core.rest.resources.taps.reports.tables.vnc;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;

import java.util.List;

@AutoValue
public abstract class VncSessionsReport {

    public abstract List<VncSessionReport> sessions();

    @JsonCreator
    public static VncSessionsReport create(@JsonProperty("sessions") List<VncSessionReport> sessions) {
        return new AutoValue_VncSessionsReport(sessions);
    }

}
