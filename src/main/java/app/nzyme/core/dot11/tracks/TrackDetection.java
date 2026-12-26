package app.nzyme.core.dot11.tracks;

import com.google.auto.value.AutoValue;

import java.util.List;

@AutoValue
public abstract class TrackDetection {

    public abstract List<Track> tracks();

    public abstract int windowMinutes();

    public abstract boolean limited();

    public abstract int tracksAtSameTime();

    public abstract boolean splitSignal();

    public boolean simultaneousTracks() {
        return tracksAtSameTime() > 0;
    }

    // A detection that reached the maximum number of tracks may have left out tracks at the same time.
    public boolean raisesAlert() {
        return simultaneousTracks() || limited();
    }

    public static TrackDetection create(List<Track> tracks, int windowMinutes, boolean limited, int tracksAtSameTime, boolean splitSignal) {
        return new AutoValue_TrackDetection(tracks, windowMinutes, limited, tracksAtSameTime, splitSignal);
    }

}
