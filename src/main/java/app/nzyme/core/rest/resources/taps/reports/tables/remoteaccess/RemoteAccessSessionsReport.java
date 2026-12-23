package app.nzyme.core.rest.resources.taps.reports.tables.remoteaccess;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

import java.util.List;

@AutoValue
public abstract class RemoteAccessSessionsReport {

    @Nullable
    public abstract List<RemoteAccessSessionReport> sessions();

    @JsonCreator
    public static RemoteAccessSessionsReport create(@JsonProperty("sessions") List<RemoteAccessSessionReport> sessions) {
        return new AutoValue_RemoteAccessSessionsReport(sessions);
    }

}
