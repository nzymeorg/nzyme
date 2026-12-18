package app.nzyme.core.dot11.tracks;

import app.nzyme.core.dot11.db.SignalTrackHistogramEntry;
import app.nzyme.core.dot11.tracks.db.TrackDetectorConfig;
import com.google.auto.value.AutoValue;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import org.joda.time.DateTime;

import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public class TrackDetector {

    public static final TrackDetectorConfig DEFAULT_CONFIG = TrackDetectorConfig.create(10, 4, 10);

    public static final int SIGNAL_MINIMUM = -100;
    private static final int SIGNALS = 100;

    private static final int[] WINDOW_MINUTES = {1, 2, 3, 5, 10, 15};
    private static final long WINDOW_TARGET_FRAMES = 200;
    private static final long WINDOW_MINIMUM_FRAMES = 30;

    private static final long SIGNAL_MINIMUM_FRAMES = 2;
    private static final long SEGMENT_MINIMUM_FRAMES = 5;

    // A signal that moves from one strength to another shows both in the one window the move falls into.
    private static final int TRACK_MINIMUM_WINDOWS = 2;

    public static final int MAXIMUM_TRACKS = 50;

    // Without this ceiling, a transmitter that floods the channel raises the frame threshold above the access point.
    private static final int PEAK_CEILING_FACTOR = 3;

    // Of this many windows with tracks at the same time, one more may lie between them without.
    private static final int WINDOWS_PER_TOLERATED_WINDOW = 5;

    public static TrackDetection detect(TrackDetectorHeatmapData heatmap, TrackDetectorConfig config) {
        int windowMinutes = WINDOW_MINUTES[WINDOW_MINUTES.length - 1];
        List<Window> windows = Lists.newArrayList();
        for (int candidate : WINDOW_MINUTES) {
            windows = buildWindows(heatmap, candidate);
            windowMinutes = candidate;

            if (medianFrames(windows) >= WINDOW_TARGET_FRAMES) {
                break;
            }
        }

        windows.removeIf(window -> window.frames < WINDOW_MINIMUM_FRAMES);

        long peakCeiling = PEAK_CEILING_FACTOR * medianPeak(windows);

        List<TrackBuilder> tracks = Lists.newArrayList();
        boolean limited = false;
        for (int i = 0; i < windows.size(); i++) {
            limited |= assign(findSegments(windows.get(i), peakCeiling, config), tracks, windows.get(i), i, config);
        }

        int requiredWindows = Math.max(
                TRACK_MINIMUM_WINDOWS, (int) Math.ceil(config.minimumDuration() / (double) windowMinutes)
        );
        tracks.removeIf(track -> track.windows.cardinality() < requiredWindows);

        markSimultaneous(tracks, windows, requiredWindows);

        ImmutableList.Builder<Track> result = new ImmutableList.Builder<>();
        tracks.stream()
                .map(track -> track.build(config))
                .sorted(Comparator.comparing(Track::start).thenComparing(Track::centerline))
                .forEach(result::add);

        return TrackDetection.create(result.build(), windowMinutes, limited);
    }

    private static List<Window> buildWindows(TrackDetectorHeatmapData heatmap, int windowMinutes) {
        Map<Long, Window> windows = Maps.newTreeMap();
        for (int row = 0; row < heatmap.y().size(); row++) {
            DateTime timestamp = heatmap.y().get(row);
            long key = Math.floorDiv(timestamp.getMillis() / 60000, (long) windowMinutes);

            Window window = windows.computeIfAbsent(key, k -> new Window(k, timestamp));
            if (timestamp.isBefore(window.first)) {
                window.first = timestamp;
            }
            if (timestamp.isAfter(window.last)) {
                window.last = timestamp;
            }

            List<Long> signals = heatmap.z().get(row);
            for (int i = 0; i < SIGNALS && i < signals.size(); i++) {
                window.signals[i] += signals.get(i);
                window.frames += signals.get(i);
            }
        }

        return Lists.newArrayList(windows.values());
    }

    private static long medianFrames(List<Window> windows) {
        if (windows.isEmpty()) {
            return 0;
        }

        return windows.stream().mapToLong(window -> window.frames).sorted().skip(windows.size() / 2).findFirst().orElse(0);
    }

    private static long medianPeak(List<Window> windows) {
        return windows.stream().mapToLong(Window::peak).sorted().skip(windows.size() / 2).findFirst().orElse(0);
    }

    private static List<Segment> findSegments(Window window, long peakCeiling, TrackDetectorConfig config) {
        long threshold = threshold(Math.min(window.peak(), peakCeiling), config);

        List<Segment> segments = Lists.newArrayList();
        Segment current = null;
        for (int i = 0; i < SIGNALS; i++) {
            long frames = window.signals[i];
            if (frames < threshold) {
                continue;
            }

            int signal = SIGNAL_MINIMUM + i;
            if (current == null || signal - current.max - 1 > config.gapThreshold()) {
                current = new Segment(signal);
                segments.add(current);
            }

            current.max = signal;
            current.frames += frames;
            current.weightedSignals += (double) frames * signal;
        }

        segments.removeIf(segment -> segment.frames < SEGMENT_MINIMUM_FRAMES);

        return segments;
    }

    private static long threshold(long peak, TrackDetectorConfig config) {
        return Math.max(SIGNAL_MINIMUM_FRAMES, (long) Math.ceil(peak * config.frameThreshold() / 100.0));
    }

    // Returns if the maximum number of tracks was reached.
    private static boolean assign(List<Segment> segments,
                               List<TrackBuilder> tracks,
                               Window window,
                               int windowIndex,
                               TrackDetectorConfig config) {
        List<Candidate> candidates = Lists.newArrayList();
        for (int s = 0; s < segments.size(); s++) {
            Segment segment = segments.get(s);
            for (int t = 0; t < tracks.size(); t++) {
                TrackBuilder track = tracks.get(t);
                int between = Math.max(segment.min - track.lastMax, track.lastMin - segment.max) - 1;
                if (between <= config.gapThreshold()) {
                    candidates.add(new Candidate(s, t, Math.abs(segment.center() - track.lastCenter), track.lastWindow));
                }
            }
        }

        candidates.sort(Comparator.comparingDouble(Candidate::distance)
                .thenComparing(Candidate::lastWindow, Comparator.reverseOrder())
                .thenComparingInt(Candidate::track)
                .thenComparingInt(Candidate::segment));

        BitSet assignedSegments = new BitSet();
        BitSet assignedTracks = new BitSet();
        for (Candidate candidate : candidates) {
            if (assignedSegments.get(candidate.segment()) || assignedTracks.get(candidate.track())) {
                continue;
            }

            assignedSegments.set(candidate.segment());
            assignedTracks.set(candidate.track());
            tracks.get(candidate.track()).add(segments.get(candidate.segment()), window, windowIndex);
        }

        boolean limited = false;
        for (int s = 0; s < segments.size(); s++) {
            if (assignedSegments.get(s)) {
                continue;
            }

            TrackBuilder track = new TrackBuilder(window.first);
            track.add(segments.get(s), window, windowIndex);

            if (tracks.size() < MAXIMUM_TRACKS) {
                tracks.add(track);
                continue;
            }

            // Many short forged tracks must not keep a transmitter that stays from becoming a track.
            limited = true;
            tracks.stream()
                    .filter(existing -> existing.lastWindow < windowIndex)
                    .min(Comparator.<TrackBuilder>comparingInt(existing -> existing.windows.cardinality())
                            .thenComparingInt(existing -> existing.lastWindow))
                    .ifPresent(leastSeen -> tracks.set(tracks.indexOf(leastSeen), track));
        }

        return limited;
    }

    // Any two tracks count and windows may be missing in between, or a transmitter that changes its signal strength
    // or pauses now and then gets around the alert.
    private static void markSimultaneous(List<TrackBuilder> tracks, List<Window> windows, int requiredWindows) {
        List<Integer> shared = Lists.newArrayList();
        for (int i = 0; i < windows.size(); i++) {
            int window = i;
            if (tracks.stream().filter(track -> track.windows.get(window)).count() >= 2) {
                shared.add(i);
            }
        }

        int span = requiredWindows + requiredWindows / WINDOWS_PER_TOLERATED_WINDOW;
        for (int first = 0; first + requiredWindows <= shared.size(); first++) {
            int from = shared.get(first);
            int to = shared.get(first + requiredWindows - 1);
            if (to - from >= span || pauseBetween(windows, from, to)) {
                continue;
            }

            BitSet run = new BitSet();
            shared.subList(first, first + requiredWindows).forEach(run::set);
            tracks.stream().filter(track -> track.windows.intersects(run)).forEach(track -> track.simultaneous = true);
        }
    }

    // Windows without enough frames are left out, which is no pause. More than two of them in a row are.
    private static boolean pauseBetween(List<Window> windows, int from, int to) {
        for (int i = from; i < to; i++) {
            if (windows.get(i + 1).key - windows.get(i).key > 3) {
                return true;
            }
        }

        return false;
    }

    public static TrackDetectorHeatmapData toChartAxisMaps(List<SignalTrackHistogramEntry> signals) {
        Map<DateTime, Map<Integer, Long>> aggregated = Maps.newTreeMap();
        for (SignalTrackHistogramEntry signal : signals) {
            if (!aggregated.containsKey(signal.bucket())) {
                aggregated.put(signal.bucket(), Maps.newHashMap());
            }

            aggregated.get(signal.bucket()).put(signal.signalStrength(), signal.frameCount());
        }

        List<List<Long>> z = Lists.newArrayList();
        List<DateTime> y = Lists.newArrayList();

        for (Map.Entry<DateTime, Map<Integer, Long>> entry : aggregated.entrySet()) {
            List<Long> bucketSignals = Lists.newArrayList();
            for(int cnt = SIGNAL_MINIMUM; cnt < 0; cnt++) {
                bucketSignals.add(entry.getValue().getOrDefault(cnt, 0L));
            }

            z.add(bucketSignals);
            y.add(entry.getKey());
        }

        return TrackDetectorHeatmapData.create(z, y);
    }

    private static final class Window {

        private final long key;
        private final long[] signals = new long[SIGNALS];
        private long frames = 0;
        private DateTime first;
        private DateTime last;

        private Window(long key, DateTime timestamp) {
            this.key = key;
            this.first = timestamp;
            this.last = timestamp;
        }

        private long peak() {
            long peak = 0;
            for (long frames : signals) {
                peak = Math.max(peak, frames);
            }

            return peak;
        }

    }

    private static final class Segment {

        private final int min;
        private int max;
        private long frames = 0;
        private double weightedSignals = 0;

        private Segment(int signal) {
            this.min = signal;
            this.max = signal;
        }

        private double center() {
            return weightedSignals / frames;
        }

    }

    private record Candidate(int segment, int track, double distance, int lastWindow) { }

    private static final class TrackBuilder {

        private final DateTime start;
        private final BitSet windows = new BitSet();
        private final long[] signals = new long[SIGNALS];
        private DateTime end;
        private int lastMin;
        private int lastMax;
        private double lastCenter;
        private int lastWindow;
        private boolean simultaneous = false;

        private TrackBuilder(DateTime start) {
            this.start = start;
        }

        private void add(Segment segment, Window window, int windowIndex) {
            windows.set(windowIndex);
            end = window.last;
            for (int signal = segment.min; signal <= segment.max; signal++) {
                signals[signal - SIGNAL_MINIMUM] += window.signals[signal - SIGNAL_MINIMUM];
            }
            lastMin = segment.min;
            lastMax = segment.max;
            lastCenter = segment.center();
            lastWindow = windowIndex;
        }

        private Track build(TrackDetectorConfig config) {
            long peak = 0;
            for (long frames : signals) {
                peak = Math.max(peak, frames);
            }

            long threshold = threshold(peak, config);
            int min = 0;
            int max = SIGNAL_MINIMUM;
            long frames = 0;
            double weightedSignals = 0;
            for (int i = 0; i < SIGNALS; i++) {
                if (signals[i] < threshold) {
                    continue;
                }

                int signal = SIGNAL_MINIMUM + i;
                min = Math.min(min, signal);
                max = Math.max(max, signal);
                frames += signals[i];
                weightedSignals += (double) signals[i] * signal;
            }

            return Track.create(start, end, (int) Math.round(weightedSignals / frames), min, max, simultaneous);
        }

    }

    @AutoValue
    public static abstract class TrackDetectorHeatmapData {

        public abstract List<List<Long>> z();
        public abstract List<DateTime> y();

        public static TrackDetectorHeatmapData create(List<List<Long>> z, List<DateTime> y) {
            return builder()
                    .z(z)
                    .y(y)
                    .build();
        }

        public static Builder builder() {
            return new AutoValue_TrackDetector_TrackDetectorHeatmapData.Builder();
        }

        @AutoValue.Builder
        public abstract static class Builder {
            public abstract Builder z(List<List<Long>> z);

            public abstract Builder y(List<DateTime> y);

            public abstract TrackDetectorHeatmapData build();
        }
    }

}
