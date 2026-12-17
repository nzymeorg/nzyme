package app.nzyme.core.ethernet.beacons;

import app.nzyme.core.ethernet.beacons.db.BeaconEntry;
import app.nzyme.core.ethernet.beacons.db.BeaconExclusionEntry;
import app.nzyme.core.ethernet.beacons.db.BeaconSourceEntry;
import org.joda.time.DateTime;
import org.testng.annotations.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.testng.Assert.*;

public class BeaconExclusionsTest {

    private static final DateTime NOW = DateTime.now();

    private static final BeaconEntry BEACON = BeaconEntry.create(1, UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), "TLS", "key", "example.com", "203.0.113.5", 443, false, "Test", null, "UNKNOWN", null,
            2, 10, 60, 0, null, NOW, NOW, NOW, NOW);

    private static final BeaconSourceEntry SOURCE_A = source(1, "10.0.0.1", "74:56:3C:43:77:AF");
    private static final BeaconSourceEntry SOURCE_B = source(2, "10.0.0.2", null);

    private static BeaconSourceEntry source(long id, String address, String mac) {
        return BeaconSourceEntry.create(id, UUID.randomUUID(), 1, address, mac, 5, 60, 0, 1, NOW, NOW, NOW, NOW);
    }

    private static BeaconExclusionEntry exclusion(long id, String host, String sourceCidr, String sourceMac) {
        return BeaconExclusionEntry.create(id, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "Exclusion " + id, null, true, null, host, null, null, sourceCidr, sourceMac, 0, null, null, null, null,
                NOW, NOW);
    }

    private static BeaconExclusions.BeaconMatch match(List<BeaconSourceEntry> sources,
                                                      BeaconExclusionEntry... exclusions) {
        Map<BeaconExclusionEntry, BeaconExclusionMatcher> compiled = new LinkedHashMap<>();
        for (BeaconExclusionEntry exclusion : exclusions) {
            compiled.put(exclusion, BeaconExclusionMatcher.create(exclusion));
        }

        return BeaconExclusions.matchBeacon(BEACON, sources, compiled);
    }

    @Test
    public void testDestinationOnlyIsComplete() {
        BeaconExclusionEntry exclusion = exclusion(1, "example.com", null, null);
        BeaconExclusions.BeaconMatch match = match(List.of(), exclusion);

        assertEquals(match.exclusions(), List.of(exclusion));
        assertTrue(match.complete());
    }

    @Test
    public void testOtherDestinationDoesNotMatch() {
        BeaconExclusions.BeaconMatch match = match(List.of(SOURCE_A), exclusion(1, "example.org", "10.0.0.1", null));

        assertTrue(match.exclusions().isEmpty());
        assertFalse(match.complete());
    }

    @Test
    public void testDeviceThatDoesNotCallTheBeaconDoesNotMatch() {
        BeaconExclusions.BeaconMatch match = match(List.of(SOURCE_A, SOURCE_B), exclusion(1, null, "10.9.9.9", null));

        assertTrue(match.exclusions().isEmpty());
        assertFalse(match.complete());
    }

    @Test
    public void testSomeDevicesArePartial() {
        BeaconExclusionEntry exclusion = exclusion(1, "example.com", null, "74:56:3C:43:77:AF");
        BeaconExclusions.BeaconMatch match = match(List.of(SOURCE_A, SOURCE_B), exclusion);

        assertEquals(match.exclusions(), List.of(exclusion));
        assertFalse(match.complete());
    }

    @Test
    public void testAllDevicesAreComplete() {
        assertTrue(match(List.of(SOURCE_A, SOURCE_B), exclusion(1, null, "10.0.0.0/24", null)).complete());
    }

    @Test
    public void testSeveralExclusionsCoverAllDevicesTogether() {
        BeaconExclusionEntry a = exclusion(1, null, "10.0.0.1", null);
        BeaconExclusionEntry b = exclusion(2, null, "10.0.0.2", null);
        BeaconExclusions.BeaconMatch match = match(List.of(SOURCE_A, SOURCE_B), a, b);

        assertEquals(match.exclusions(), List.of(a, b));
        assertTrue(match.complete());
    }

    @Test
    public void testSameDeviceMatchedTwiceIsNotComplete() {
        assertFalse(match(List.of(SOURCE_A, SOURCE_B), exclusion(1, null, "10.0.0.1", null),
                exclusion(2, null, null, "74:56:3C:43:77:AF")).complete());
    }

}
