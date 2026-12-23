package app.nzyme.core.rest.resources.taps.reports.tables.snmp;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

import java.util.List;

@AutoValue
public abstract class SnmpReport {

    @Nullable
    public abstract List<SnmpPairReport> pairs();

    @JsonCreator
    public static SnmpReport create(@JsonProperty("pairs") List<SnmpPairReport> pairs) {
        return new AutoValue_SnmpReport(pairs);
    }

}
