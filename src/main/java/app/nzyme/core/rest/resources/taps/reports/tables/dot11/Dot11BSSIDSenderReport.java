package app.nzyme.core.rest.resources.taps.reports.tables.dot11;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import jakarta.annotation.Nullable;

@AutoValue
public abstract class Dot11BSSIDSenderReport {

    @Nullable
    public abstract Long startedAgeMs();
    @Nullable
    public abstract Long fixedTimestamp();
    public abstract long frames();
    @Nullable
    public abstract Float signalStrength();

    @JsonCreator
    public static Dot11BSSIDSenderReport create(@JsonProperty("started_age_ms") @Nullable Long startedAgeMs,
                                                @JsonProperty("fixed_timestamp") @Nullable Long fixedTimestamp,
                                                @JsonProperty("frames") long frames,
                                                @JsonProperty("signal_strength") @Nullable Float signalStrength) {
        return new AutoValue_Dot11BSSIDSenderReport(startedAgeMs, fixedTimestamp, frames, signalStrength);
    }

}
