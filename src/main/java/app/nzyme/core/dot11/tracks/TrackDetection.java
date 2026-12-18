package app.nzyme.core.dot11.tracks;

import com.google.auto.value.AutoValue;

import java.util.List;

@AutoValue
public abstract class TrackDetection {

    public abstract List<Track> tracks();

    public abstract int windowMinutes();

    public abstract boolean limited();

    public boolean simultaneousTracks() {
        return simultaneousTrackCount() > 0;
    }

    public int simultaneousTrackCount() {
        return (int) tracks().stream().filter(Track::simultaneous).count();
    }

    // A detection that reached the maximum number of tracks may have left out tracks at the same time.
    public boolean raisesAlert() {
        return simultaneousTracks() || limited();
    }

    public static TrackDetection create(List<Track> tracks, int windowMinutes, boolean limited) {
        return new AutoValue_TrackDetection(tracks, windowMinutes, limited);
    }

}
