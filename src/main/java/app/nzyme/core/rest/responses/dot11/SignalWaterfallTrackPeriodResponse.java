package app.nzyme.core.rest.responses.dot11;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.google.auto.value.AutoValue;
import org.joda.time.DateTime;

@AutoValue
public abstract class SignalWaterfallTrackPeriodResponse {

    @JsonProperty("start")
    public abstract DateTime start();

    @JsonProperty("end")
    public abstract DateTime end();

    public static SignalWaterfallTrackPeriodResponse create(DateTime start, DateTime end) {
        return new AutoValue_SignalWaterfallTrackPeriodResponse(start, end);
    }

}
