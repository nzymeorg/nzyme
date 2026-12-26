package app.nzyme.core.dot11.bandits;

import app.nzyme.core.util.TimeRange;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

public class BanditSenders {

    /*
     * A device is known by the clock in the timestamps of its frames. A running clock is known by the time it
     * started at. A fixed clock stands still or moves very slowly, and is known by its value.
     */
    public enum Clock { RUNNING, FIXED }

    // Value in milliseconds, whole seconds: the start time of a running clock, the timestamp of a fixed one.
    public record Id(Clock clock, long value) {

        public static Id running(DateTime startedAt) {
            return new Id(Clock.RUNNING, Math.floorDiv(startedAt.getMillis(), 1000L) * 1000);
        }

        public static Id fixed(long timestampMicros) {
            // Not floored: the lowest timestamps would leave the range.
            return new Id(Clock.FIXED, timestampMicros / 1_000_000 * 1000);
        }

        public static Optional<Id> parse(@Nullable String id) {
            if (id == null) {
                return Optional.empty();
            }

            String[] parts = id.trim().split(":", 2);
            try {
                return Optional.of(new Id(Clock.valueOf(parts[0]), Long.parseLong(parts[1])));
            } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
                return Optional.empty();
            }
        }

        @Override
        public String toString() {
            return clock + ":" + value;
        }

        @Nullable
        public DateTime startedAt() {
            return clock == Clock.RUNNING ? new DateTime(value) : null;
        }

        // As the field of the frame holds it: unsigned, in microseconds.
        @Nullable
        public String fixedTimestamp() {
            return clock == Clock.FIXED ? Long.toUnsignedString(value * 1000) : null;
        }

    }

    // The taps calculate a start time on their own clocks, and the clock of the device drifts between reports.
    public static final int TOLERANCE_SECONDS = 3;

    public static final int FOLLOWED_FOR_HOURS = 24;

    private static final int BUCKETS_WITH_ANOTHER = 3;

    private static final int MAX_SENDERS_COMPARED_PER_BUCKET = 32;

    public record Recorded(DateTime bucket,
                           Id id,
                           Set<UUID> taps,
                           @Nullable Double signalStrength,
                           DateTime firstSeen,
                           DateTime lastSeen) { }

    public record Sender(Id id,
                         DateTime firstSeen,
                         DateTime lastSeen,
                         int tapCount,
                         @Nullable Integer signalStrength,
                         boolean seenWithOthers,
                         NavigableMap<Long, long[]> valuesOfBuckets) {

        public boolean recorded(long bucket, Id recorded) {
            long[] values = valuesOfBuckets.get(bucket);

            return values != null && recorded.clock() == id.clock()
                    && recorded.value() >= values[0] && recorded.value() <= values[1];
        }

        public Optional<long[]> valuesWithin(TimeRange timeRange, long bucketMs) {
            Map<Long, long[]> buckets = valuesOfBuckets.subMap(
                    timeRange.from().getMillis() - bucketMs, false, timeRange.to().getMillis(), true);
            if (buckets.isEmpty()) {
                return Optional.empty();
            }

            long earliest = Long.MAX_VALUE;
            long latest = Long.MIN_VALUE;
            for (long[] values : buckets.values()) {
                earliest = Math.min(earliest, values[0]);
                latest = Math.max(latest, values[1]);
            }

            return Optional.of(new long[] { earliest, latest });
        }

    }

    private static final class Followed {

        private final Clock clock;
        private long value;
        private long bucket;
        private long firstSeen;
        private long lastSeen;
        private final Set<UUID> taps = new HashSet<>();
        @Nullable
        private Double signalStrength;
        private final Map<Followed, Integer> bucketsWith = new HashMap<>();
        private final TreeMap<Long, long[]> valuesOfBuckets = new TreeMap<>();

        private Followed(Clock clock, long value, Recorded row) {
            this.clock = clock;
            this.value = value;
            this.bucket = row.bucket().getMillis();
            this.firstSeen = row.firstSeen().getMillis();
            this.lastSeen = row.lastSeen().getMillis();
        }

    }

    // Takes what was recorded ordered by bucket.
    public static List<Sender> of(List<Recorded> recorded, DateTime until) {
        long tolerance = TOLERANCE_SECONDS * 1000L;
        long followedFor = FOLLOWED_FOR_HOURS * 3600_000L;

        Map<Clock, TreeMap<Long, Followed>> followedOfClocks = new EnumMap<>(Clock.class);
        List<Followed> all = new ArrayList<>();
        Set<Followed> ofBucket = new HashSet<>();
        long currentBucket = Long.MIN_VALUE;

        for (Recorded row : recorded) {
            long bucket = row.bucket().getMillis();
            long value = row.id().value();
            TreeMap<Long, Followed> followed = followedOfClocks.computeIfAbsent(row.id().clock(), c -> new TreeMap<>());

            if (bucket != currentBucket) {
                countBucket(ofBucket);
                currentBucket = bucket;
            }

            Followed sender = null;
            for (Map.Entry<Long, Followed> near : new ArrayList<>(
                    followed.subMap(value - tolerance, true, value + tolerance, true).entrySet())) {
                if (bucket - near.getValue().bucket > followedFor) {
                    followed.remove(near.getKey());
                } else if (sender == null
                        || Math.abs(near.getKey() - value) < Math.abs(sender.value - value)) {
                    sender = near.getValue();
                }
            }

            if (sender == null) {
                sender = new Followed(row.id().clock(), value, row);
                all.add(sender);
                followed.put(value, sender);
            } else if (sender.bucket != bucket) {
                followed.remove(sender.value);
                sender.value = value;
                sender.bucket = bucket;
                sender.signalStrength = null;
                followed.put(value, sender);
            }

            sender.taps.addAll(row.taps());
            sender.firstSeen = Math.min(sender.firstSeen, row.firstSeen().getMillis());
            sender.lastSeen = Math.max(sender.lastSeen, row.lastSeen().getMillis());
            if (row.signalStrength() != null
                    && (sender.signalStrength == null || row.signalStrength() > sender.signalStrength)) {
                sender.signalStrength = row.signalStrength();
            }

            long[] values = sender.valuesOfBuckets.computeIfAbsent(bucket, k -> new long[] { value, value });
            values[0] = Math.min(values[0], value);
            values[1] = Math.max(values[1], value);

            ofBucket.add(sender);
        }
        countBucket(ofBucket);

        return all.stream()
                .sorted(Comparator.comparingLong((Followed sender) -> sender.bucket)
                        .thenComparing(sender -> sender.clock, Comparator.reverseOrder())
                        .thenComparingLong(sender -> sender.value).reversed())
                .map(sender -> new Sender(
                        new Id(sender.clock, sender.value),
                        new DateTime(sender.firstSeen),
                        new DateTime(Math.min(sender.lastSeen, until.getMillis())),
                        sender.taps.size(),
                        sender.signalStrength == null ? null : (int) Math.round(sender.signalStrength),
                        sender.bucketsWith.values().stream().anyMatch(buckets -> buckets >= BUCKETS_WITH_ANOTHER),
                        sender.valuesOfBuckets
                ))
                .toList();
    }

    private static void countBucket(Set<Followed> ofBucket) {
        if (ofBucket.size() > 1 && ofBucket.size() <= MAX_SENDERS_COMPARED_PER_BUCKET) {
            for (Followed sender : ofBucket) {
                for (Followed other : ofBucket) {
                    if (sender != other) {
                        sender.bucketsWith.merge(other, 1, Integer::sum);
                    }
                }
            }
        }
        ofBucket.clear();
    }

}
