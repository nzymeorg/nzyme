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

    public static final TrackDetectorConfig DEFAULT_CONFIG = TrackDetectorConfig.create(20, 4, 10);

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
    private static final int CEILING_FACTOR = 3;

    // Of this many windows with tracks at the same time, one more may lie between them without.
    private static final int WINDOWS_PER_TOLERATED_WINDOW = 5;

    private static final int BASELINE_WINDOWS = 8;
    private static final int BASELINE_SEARCH_WINDOWS = 240;

    private static final double BASELINE_DEVIATIONS = 2;

    // Turns a median absolute deviation into the standard deviation of normally distributed counts.
    private static final double DEVIATION_OF_MEDIAN_DISTANCE = 1.4826;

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

        long peakCeiling = CEILING_FACTOR * medianPeak(windows);

        List<List<Segment>> segments = Lists.newArrayList();
        for (Window window : windows) {
            segments.add(findSegments(window, peakCeiling, config));
        }

        long strongestCeiling = CEILING_FACTOR * medianStrongest(segments);

        List<TrackBuilder> tracks = Lists.newArrayList();
        boolean limited = false;
        for (int i = 0; i < windows.size(); i++) {
            removeWeak(segments.get(i), strongestCeiling, config);
            limited |= assign(segments.get(i), tracks, windows.get(i), i, config);
        }

        int requiredWindows = Math.max(
                TRACK_MINIMUM_WINDOWS, (int) Math.ceil(config.minimumDuration() / (double) windowMinutes)
        );
        tracks.removeIf(track -> track.windows.cardinality() < requiredWindows);

        Simultaneity simultaneity = markSimultaneous(tracks, windows, requiredWindows);

        ImmutableList.Builder<Track> result = new ImmutableList.Builder<>();
        for (TrackBuilder track : tracks) {
            track.periods = periods(track, windows);
        }
        tracks.stream()
                .map(track -> track.build(config))
                .sorted(Comparator.comparing(Track::start).thenComparing(Track::centerline))
                .forEach(result::add);

        return TrackDetection.create(
                result.build(), windowMinutes, limited, simultaneity.tracksAtSameTime(), simultaneity.splitSignal()
        );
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

    private static long medianStrongest(List<List<Segment>> segments) {
        return segments.stream().mapToLong(TrackDetector::strongest).sorted().skip(segments.size() / 2).findFirst().orElse(0);
    }

    private static long strongest(List<Segment> segments) {
        return segments.stream().mapToLong(segment -> segment.frames).max().orElse(0);
    }

    private static void removeWeak(List<Segment> segments, long strongestCeiling, TrackDetectorConfig config) {
        long required = threshold(Math.min(strongest(segments), strongestCeiling), config);
        segments.removeIf(segment -> segment.frames < required);
    }

    private static List<Segment> findSegments(Window window, long peakCeiling, TrackDetectorConfig config) {
        long threshold = valueThreshold(Math.min(window.peak(), peakCeiling), config);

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

    private static long valueThreshold(long peak, TrackDetectorConfig config) {
        return Math.max(
                SIGNAL_MINIMUM_FRAMES,
                (long) Math.ceil(peak * config.frameThreshold() / 100.0)
        );
    }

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
    private static Simultaneity markSimultaneous(List<TrackBuilder> tracks, List<Window> windows, int requiredWindows) {
        TrackFrames frames = new TrackFrames(windows.size());
        for (TrackBuilder track : tracks) {
            track.frames.forEach(frames::add);
        }

        List<Integer> shared = Lists.newArrayList();
        List<Integer> tracksInShared = Lists.newArrayList();
        for (int i = 0; i < windows.size(); i++) {
            if (frames.tracks[i] >= 2) {
                shared.add(i);
                tracksInShared.add(frames.tracks[i]);
            }
        }

        int tracksAtSameTime = 0;
        boolean splitSignal = false;
        int span = requiredWindows + requiredWindows / WINDOWS_PER_TOLERATED_WINDOW;
        for (int first = 0; first + requiredWindows <= shared.size(); first++) {
            int from = shared.get(first);
            int to = shared.get(first + requiredWindows - 1);
            if (to - from >= span || pauseBetween(windows, from, to)) {
                continue;
            }

            if (framesOfOneTransmitter(shared.subList(first, first + requiredWindows), frames, windows, tracks)) {
                splitSignal = true;
                continue;
            }

            BitSet run = new BitSet();
            shared.subList(first, first + requiredWindows).forEach(run::set);
            tracks.stream().filter(track -> track.windows.intersects(run)).forEach(track -> track.simultaneous = true);

            int together = tracksInShared.subList(first, first + requiredWindows).stream()
                    .mapToInt(Integer::intValue).min().orElse(0);
            tracksAtSameTime = Math.max(tracksAtSameTime, together);
        }

        return new Simultaneity(tracksAtSameTime, splitSignal);
    }

    // A second transmitter adds its frames to those of the first. One transmitter at two signal strengths has the
    // frames that the windows with one track around it have. Frames are counted in the signal ranges of the two
    // tracks, so that frames sent at other strengths cannot raise what is usual.
    private static boolean framesOfOneTransmitter(List<Integer> run,
                                                  TrackFrames frames,
                                                  List<Window> windows,
                                                  List<TrackBuilder> tracks) {
        List<TrackBuilder> pair = tracks.stream()
                .filter(track -> run.stream().anyMatch(track.frames::containsKey))
                .toList();
        if (pair.size() != 2) {
            return false;
        }

        boolean[][] ranges = {pair.get(0).range(), pair.get(1).range()};
        boolean[] both = new boolean[SIGNALS];
        for (int i = 0; i < SIGNALS; i++) {
            both[i] = ranges[0][i] || ranges[1][i];
        }

        double total = 0;
        double second = 0;
        double[] framesOfTrack = new double[2];
        for (int window : run) {
            if (frames.tracks[window] != 2) {
                return false;
            }

            total += windows.get(window).framesIn(both);
            second += frames.total[window] - frames.strongest[window];
            for (int track = 0; track < 2; track++) {
                framesOfTrack[track] += pair.get(track).frames.getOrDefault(window, 0L);
            }
        }
        total /= run.size();
        second /= run.size();
        framesOfTrack[0] /= run.size();
        framesOfTrack[1] /= run.size();

        List<Long> baseline = Lists.newArrayList();
        for (int distance = 1; distance <= BASELINE_SEARCH_WINDOWS && baseline.size() < BASELINE_WINDOWS; distance++) {
            for (int candidate : new int[]{run.get(0) - distance, run.get(run.size() - 1) + distance}) {
                if (candidate < 0 || candidate >= windows.size() || frames.tracks[candidate] != 1
                        || baseline.size() >= BASELINE_WINDOWS) {
                    continue;
                }

                int present = pair.get(0).frames.containsKey(candidate) ? 0
                        : (pair.get(1).frames.containsKey(candidate) ? 1 : -1);
                if (present < 0) {
                    continue;
                }

                // A second transmitter just below the frame threshold is no track in this window, but it is there.
                int other = 1 - present;
                if (windows.get(candidate).framesIn(ranges[other]) >= framesOfTrack[other] / 2) {
                    continue;
                }

                baseline.add(windows.get(candidate).framesIn(both));
            }
        }

        if (baseline.size() < BASELINE_WINDOWS) {
            return false;
        }

        // The newest window of a range and windows next to an outage are partly recorded. The median distance
        // from the median is not moved by one of them, a standard deviation is.
        double usual = baseline.stream().sorted().skip(baseline.size() / 2).findFirst().orElse(0L);
        double deviation = DEVIATION_OF_MEDIAN_DISTANCE * baseline.stream()
                .map(value -> Math.abs(value - usual))
                .sorted()
                .skip(baseline.size() / 2)
                .findFirst()
                .orElse(0.0) / Math.sqrt(run.size());

        // Half of the weaker track is the rise that still counts as none. It has to stand out from the differences
        // between windows, or a second transmitter with few frames would pass as a split signal.
        return second / 2 >= BASELINE_DEVIATIONS * deviation && total <= usual + second / 2;
    }

    private static List<TrackPeriod> periods(TrackBuilder track, List<Window> windows) {
        ImmutableList.Builder<TrackPeriod> periods = new ImmutableList.Builder<>();
        int first = -1;
        int last = -1;
        for (int i = track.windows.nextSetBit(0); i >= 0; i = track.windows.nextSetBit(i + 1)) {
            if (first >= 0 && (i != last + 1 || pauseBetween(windows, last, i))) {
                periods.add(TrackPeriod.create(windows.get(first).first, windows.get(last).last));
                first = -1;
            }

            if (first < 0) {
                first = i;
            }
            last = i;
        }

        if (first >= 0) {
            periods.add(TrackPeriod.create(windows.get(first).first, windows.get(last).last));
        }

        return periods.build();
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

        private long framesIn(boolean[] range) {
            long sum = 0;
            for (int i = 0; i < SIGNALS; i++) {
                if (range[i]) {
                    sum += signals[i];
                }
            }

            return sum;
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

    private record Simultaneity(int tracksAtSameTime, boolean splitSignal) { }

    private static final class TrackFrames {

        private final int[] tracks;
        private final long[] total;
        private final long[] strongest;

        private TrackFrames(int windows) {
            this.tracks = new int[windows];
            this.total = new long[windows];
            this.strongest = new long[windows];
        }

        private void add(int window, long frames) {
            tracks[window]++;
            total[window] += frames;
            strongest[window] = Math.max(strongest[window], frames);
        }

    }

    private static final class TrackBuilder {

        private final DateTime start;
        private final BitSet windows = new BitSet();
        private final long[] signals = new long[SIGNALS];
        private final Map<Integer, Long> frames = Maps.newHashMap();
        private DateTime end;
        private int lastMin;
        private int lastMax;
        private double lastCenter;
        private int lastWindow;
        private boolean simultaneous = false;
        private List<TrackPeriod> periods;

        private TrackBuilder(DateTime start) {
            this.start = start;
        }

        private void add(Segment segment, Window window, int windowIndex) {
            windows.set(windowIndex);
            frames.put(windowIndex, segment.frames);
            end = window.last;
            for (int signal = segment.min; signal <= segment.max; signal++) {
                signals[signal - SIGNAL_MINIMUM] += window.signals[signal - SIGNAL_MINIMUM];
            }
            lastMin = segment.min;
            lastMax = segment.max;
            lastCenter = segment.center();
            lastWindow = windowIndex;
        }

        private boolean[] range() {
            int lowest = SIGNALS;
            int highest = -1;
            for (int i = 0; i < SIGNALS; i++) {
                if (signals[i] > 0) {
                    lowest = Math.min(lowest, i);
                    highest = Math.max(highest, i);
                }
            }

            boolean[] range = new boolean[SIGNALS];
            for (int i = lowest; i <= highest; i++) {
                range[i] = true;
            }

            return range;
        }

        private Track build(TrackDetectorConfig config) {
            long peak = 0;
            for (long frames : signals) {
                peak = Math.max(peak, frames);
            }

            long threshold = valueThreshold(peak, config);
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

            return Track.create(
                    start, end, (int) Math.round(weightedSignals / frames), min, max, simultaneous, periods
            );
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
