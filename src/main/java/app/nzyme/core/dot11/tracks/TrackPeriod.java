package app.nzyme.core.dot11.tracks;

import com.google.auto.value.AutoValue;
import org.joda.time.DateTime;

@AutoValue
public abstract class TrackPeriod {

    public abstract DateTime start();

    public abstract DateTime end();

    public static TrackPeriod create(DateTime start, DateTime end) {
        return new AutoValue_TrackPeriod(start, end);
    }

}
