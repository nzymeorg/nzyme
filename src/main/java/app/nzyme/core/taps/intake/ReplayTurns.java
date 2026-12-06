package app.nzyme.core.taps.intake;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/*
 * The detector threads start at the same moment, and only some of them go over late data at a time. Without turns,
 * the threads that get there first would do so every minute and the others only once those have nothing left.
 */
final class ReplayTurns {

    private static final long SHORTEST_PERIOD_MS = 60_000;
    private static final long LONGEST_PERIOD_MS = 600_000;

    // How far from its usual time a thread that was turned away is still expected back.
    private static final long EARLY_MS = 30_000;
    private static final long LATE_MS = 45_000;

    private final Map<String, Long> lastPass = new ConcurrentHashMap<>();
    private final Map<String, Long> turnedAway = new ConcurrentHashMap<>();
    private final Map<String, Long> lastAsked = new ConcurrentHashMap<>();
    private final Map<String, Long> period = new ConcurrentHashMap<>();

    // Asked once per run of a thread. No, if the free passes are needed by threads that have waited longer for one
    // and are expected back now.
    synchronized boolean mayGo(String owner, int freePasses, long nowMs) {
        Long asked = lastAsked.put(owner, nowMs);
        if (asked != null) {
            period.put(owner, Math.max(SHORTEST_PERIOD_MS, Math.min(LONGEST_PERIOD_MS, nowMs - asked)));
        }

        long ownLastPass = lastPass.getOrDefault(owner, 0L);
        int ahead = 0;
        for (Map.Entry<String, Long> other : turnedAway.entrySet()) {
            if (other.getKey().equals(owner)) {
                continue;
            }

            long waited = nowMs - other.getValue();
            long expectedAfter = period.getOrDefault(other.getKey(), SHORTEST_PERIOD_MS);
            boolean expectedBack = waited >= expectedAfter - EARLY_MS && waited <= expectedAfter + LATE_MS;

            if (expectedBack && lastPass.getOrDefault(other.getKey(), 0L) < ownLastPass) {
                ahead++;
            }
        }

        return freePasses > ahead;
    }

    synchronized void passed(String owner, long nowMs) {
        lastPass.put(owner, nowMs);
        turnedAway.remove(owner);
    }

    synchronized void turnedAway(String owner, long nowMs) {
        turnedAway.put(owner, nowMs);
    }

}
