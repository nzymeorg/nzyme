package app.nzyme.core.dot11.trilateration;

import app.nzyme.core.floorplans.FloorPlans;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import org.joda.time.DateTime;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.testng.Assert.*;

public class LocationSolverTest {

    private static final double WIDTH = 40, DEPTH = 25, FLOOR_HEIGHT = 3.5;

    private static final UUID GROUND = UUID.randomUUID(), MIDDLE = UUID.randomUUID(), TOP = UUID.randomUUID();
    private static final List<UUID> FLOOR_IDS = List.of(GROUND, MIDDLE, TOP);

    private static final List<LocationSolver.Floor> FLOORS = Lists.newArrayList();
    static {
        for (int i = 0; i < FLOOR_IDS.size(); i++) {
            FLOORS.add(new LocationSolver.Floor(FLOOR_IDS.get(i), i * FLOOR_HEIGHT, 3.0,
                    new FloorPlans.Bounds(0, 0, WIDTH, DEPTH),
                    List.of(List.of(new double[]{0, 0}, new double[]{WIDTH, 0}, new double[]{WIDTH, DEPTH}, new double[]{0, DEPTH}))));
        }
    }

    private static LocationSolver.TapPosition tap(UUID floor, double x, double y) {
        return new LocationSolver.TapPosition(UUID.randomUUID(), floor, x, y);
    }

    private static List<LocationSolver.TapPosition> corners(UUID floor) {
        return List.of(tap(floor, 3, 3), tap(floor, 37, 3), tap(floor, 37, 22), tap(floor, 3, 22));
    }

    private static double strength(LocationSolver.TapPosition tap, double power, UUID floor, double x, double y) {
        int tapFloor = FLOOR_IDS.indexOf(tap.floorId()), sourceFloor = FLOOR_IDS.indexOf(floor);
        double dz = (sourceFloor * FLOOR_HEIGHT + 1.0) - (tapFloor * FLOOR_HEIGHT + 2.0);
        double distance = Math.max(1, Math.sqrt(Math.pow(x - tap.x(), 2) + Math.pow(y - tap.y(), 2) + dz * dz));

        return power - 30.0 * Math.log10(distance) - 15.0 * Math.abs(sourceFloor - tapFloor);
    }

    private static List<LocationSolver.Reading> readings(List<LocationSolver.TapPosition> taps, int buckets, double power,
                                                         UUID floor, double x, double y) {
        List<LocationSolver.Reading> readings = Lists.newArrayList();
        for (int bucket = 0; bucket < buckets; bucket++) {
            for (LocationSolver.TapPosition tap : taps) {
                readings.add(new LocationSolver.Reading(new DateTime(60_000L * bucket), tap.uuid(),
                        strength(tap, power, floor, x, y)));
            }
        }

        return readings;
    }

    private static LocationSolver.Result solve(List<LocationSolver.TapPosition> taps, List<LocationSolver.Reading> readings) {
        return new LocationSolver().solve(FLOORS, taps, readings, LocationSolver.Source.ACCESS_POINT, null);
    }

    private static double error(LocationSolver.Position position, double x, double y) {
        return Math.hypot(position.x() - x, position.y() - y);
    }

    @Test
    public void testSourceIsFoundWhateverItsStrength() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);

        for (double power : new double[]{-20, -30, -45}) {
            LocationSolver.Result result = solve(taps, readings(taps, 5, power, GROUND, 28, 9));

            assertNotNull(result.estimate());
            assertEquals(result.estimate().floorId(), GROUND);
            assertEquals(result.likelyFloor(), GROUND);
            assertTrue(error(result.estimate(), 28, 9) < 1.5, "off by " + error(result.estimate(), 28, 9) + " at " + power);
            assertTrue(Math.abs(result.estimate().referencePower() - power) < 3);
            assertTrue(result.estimate().insidePlan());
            assertEquals(result.estimate().taps(), 4);
            assertEquals(result.positions().size(), 5);
            assertEquals(result.buckets(), 5);
            assertFalse(result.outsideOfPlan());
        }
    }

    @Test
    public void testThreeTapsAreEnough() {
        List<LocationSolver.TapPosition> taps = List.of(tap(GROUND, 3, 3), tap(GROUND, 37, 3), tap(GROUND, 20, 22));
        LocationSolver.Result result = solve(taps, readings(taps, 3, -30, GROUND, 14, 10));

        assertNotNull(result.estimate());
        assertTrue(error(result.estimate(), 14, 10) < 3, "off by " + error(result.estimate(), 14, 10));
    }

    @Test
    public void testFewerTapsYieldNeitherAPositionNorAnArea() {
        List<LocationSolver.TapPosition> taps = List.of(tap(GROUND, 3, 3), tap(GROUND, 37, 22));
        LocationSolver.Result result = solve(taps, readings(taps, 4, -30, GROUND, 10, 8));

        assertNull(result.estimate());
        assertTrue(result.positions().isEmpty());
        assertTrue(result.likelihood().isEmpty());
        assertNull(result.direction());
        assertEquals(result.likelyFloor(), GROUND);
        assertEquals(result.taps().size(), 2);
        assertEquals(result.buckets(), 4);
    }

    @Test
    public void testBucketsWithFewerTapsDoNotWidenTheArea() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        List<LocationSolver.Reading> all = readings(taps, 3, -30, GROUND, 12, 9);
        List<LocationSolver.Reading> some = Lists.newArrayList(all);
        for (LocationSolver.Reading reading : readings(taps.subList(0, 2), 9, -30, GROUND, 12, 9)) {
            some.add(new LocationSolver.Reading(reading.bucket().plusHours(1), reading.tapUuid(), reading.signalStrength()));
        }

        LocationSolver.Result full = solve(taps, all), mixed = solve(taps, some);
        assertEquals(mixed.positions().size(), 3);
        assertEquals(mixed.buckets(), 12);
        assertEquals(mixed.likelihood().get(0).cells().size(), full.likelihood().get(0).cells().size());
        assertEquals(mixed.estimate().x(), full.estimate().x(), 0.001);
    }

    @Test
    public void testTapsOnOneSpotCountOnce() {
        List<LocationSolver.TapPosition> taps = List.of(tap(GROUND, 3, 3), tap(GROUND, 3.2, 3), tap(GROUND, 37, 22));

        assertNull(solve(taps, readings(taps, 4, -30, GROUND, 10, 8)).estimate());
    }

    @Test
    public void testFloorIsFoundFromTapsOfSeveralFloors() {
        List<LocationSolver.TapPosition> taps = List.of(tap(GROUND, 3, 3), tap(GROUND, 37, 22), tap(MIDDLE, 37, 3),
                tap(MIDDLE, 3, 22), tap(TOP, 3, 3), tap(TOP, 37, 22));

        for (UUID floor : FLOOR_IDS) {
            LocationSolver.Result result = solve(taps, readings(taps, 3, -30, floor, 24, 14));

            assertNotNull(result.estimate());
            assertEquals(result.estimate().floorId(), floor);
            assertTrue(error(result.estimate(), 24, 14) < 2.5, "off by " + error(result.estimate(), 24, 14));
        }
    }

    @Test
    public void testFloorBetweenFloorsWithTapsIsConsideredAndFloorsBeyondAreNot() {
        List<LocationSolver.TapPosition> taps = Lists.newArrayList(corners(GROUND));
        taps.addAll(corners(TOP));
        LocationSolver.Result between = solve(taps, readings(taps, 3, -30, MIDDLE, 20, 12));

        assertEquals(between.likelihood().size(), 3);
        assertNotNull(between.estimate());
        assertEquals(between.estimate().floorId(), MIDDLE);

        LocationSolver.Result beyond = solve(corners(GROUND), List.of());
        assertNull(beyond.estimate());

        List<LocationSolver.TapPosition> ground = corners(GROUND);
        beyond = solve(ground, readings(ground, 3, -30, MIDDLE, 20, 12));
        assertEquals(beyond.likelihood().size(), 1);
        assertNotNull(beyond.estimate());
        assertEquals(beyond.estimate().floorId(), GROUND);
        assertTrue(error(beyond.estimate(), 20, 12) < 2);
    }

    @Test
    public void testOnlyThePassedFloorIsConsidered() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        LocationSolver.Result result = new LocationSolver().solve(FLOORS, taps, readings(taps, 3, -30, GROUND, 20, 12),
                LocationSolver.Source.ACCESS_POINT, TOP);

        assertEquals(result.likelihood().size(), 1);
        assertNotNull(result.estimate());
        assertEquals(result.estimate().floorId(), TOP);

        assertNull(new LocationSolver().solve(FLOORS, taps, readings(taps, 3, -30, GROUND, 20, 12),
                LocationSolver.Source.ACCESS_POINT, UUID.randomUUID()).estimate());
    }

    @Test
    public void testSourceNextToTheBuildingIsFoundOutsideOfThePlan() {
        // Taps along the wall the source is behind, or the readings would fit a position inside as well.
        List<LocationSolver.TapPosition> taps = Lists.newArrayList(corners(GROUND));
        taps.add(tap(GROUND, 39, 12));
        taps.add(tap(GROUND, 39, 7));
        taps.add(tap(GROUND, 39, 17));
        taps.add(tap(GROUND, 30, 12));
        taps.add(tap(GROUND, 20, 12));
        LocationSolver.Result result = solve(taps, readings(taps, 4, -30, GROUND, 47, 12));

        assertNotNull(result.estimate());
        assertFalse(result.estimate().insidePlan());
        assertTrue(result.estimate().x() > WIDTH);
        assertTrue(error(result.estimate(), 47, 12) < 3, "off by " + error(result.estimate(), 47, 12));
        assertEquals(result.outsideOfPlanPercentage(), 100.0);
        assertTrue(result.outsideOfPlan());
    }

    @Test
    public void testPositionNearerToTheTapsIsTakenIfASecondOneFitsAsWell() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);

        LocationSolver.Result inside = solve(taps, readings(taps, 3, -30, GROUND, 7, 11.3));
        assertNotNull(inside.estimate());
        assertTrue(inside.estimate().insidePlan());
        assertTrue(error(inside.estimate(), 7, 11.3) < 1.5, "off by " + error(inside.estimate(), 7, 11.3));

        LocationSolver.Result outside = solve(taps, readings(taps, 3, -30, GROUND, -9, 10));
        assertNotNull(outside.estimate());
        assertTrue(outside.estimate().insidePlan());
        assertTrue(outside.estimate().x() < 12);

        List<LocationSolver.Cell> cells = outside.likelihood().get(0).cells();
        assertTrue(cells.stream().anyMatch(cell -> cell.x() < -5 && cell.likelihood() > 0.15));
        assertTrue(cells.stream().noneMatch(cell -> cell.x() < -5 && cell.likelihood() > 0.9));
        assertTrue(cells.stream().anyMatch(cell -> cell.x() > 3 && cell.likelihood() == 1.0));
    }

    @Test
    public void testDirectionFromTheCenterOfTheTaps() {
        // The taps are around 20 / 12.5. Degrees are clockwise from the upper edge of the plan, where y is smallest.
        List<LocationSolver.TapPosition> taps = corners(GROUND);

        LocationSolver.Result right = solve(taps, readings(taps, 3, -30, GROUND, 35, 12.5));
        assertNotNull(right.direction());
        assertEquals(right.direction().degrees(), 90, 6);
        assertFalse(right.positionOutsideOfTaps());
        assertTrue(right.direction().deviation() > 0 && right.direction().deviation() <= 30);
        assertTrue(error(right.estimate(), 35, 12.5) < 2.5);

        LocationSolver.Result upRight = solve(taps, readings(taps, 3, -30, GROUND, 30, 5));
        assertNotNull(upRight.direction());
        assertEquals(upRight.direction().degrees(), Math.toDegrees(Math.atan2(10, 7.5)), 8);

        LocationSolver.Result downLeft = solve(taps, readings(taps, 3, -30, GROUND, 8, 21));
        assertNotNull(downLeft.direction());
        assertEquals(downLeft.direction().degrees(), 180 + Math.toDegrees(Math.atan2(12, 8.5)), 8);
    }

    @Test
    public void testDirectionHoldsForASourceOutsideOfTheTaps() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);

        LocationSolver.Result result = solve(taps, readings(taps, 3, -30, GROUND, 52, 2));
        assertNotNull(result.estimate());
        assertNotNull(result.direction());
        assertEquals(result.direction().degrees(), Math.toDegrees(Math.atan2(32, 10.5)), 8);
    }

    @Test
    public void testDirectionOfASourceBeyondFourTaps() {
        List<LocationSolver.TapPosition> taps = List.of(tap(GROUND, 12, 6), tap(GROUND, 26, 6), tap(GROUND, 26, 18),
                tap(GROUND, 12, 18));
        LocationSolver.Result result = solve(taps, readings(taps, 3, -30, GROUND, 34, 12));

        assertNotNull(result.direction());
        assertEquals(result.direction().degrees(), 90, 8);
        assertTrue(result.estimate().x() > 19 && result.estimate().x() < 34);
    }

    @Test
    public void testPositionNextToTheAreaBetweenTheTapsIsNotOutsideOfThem() {
        List<LocationSolver.TapPosition> taps = List.of(tap(GROUND, 3, 3), tap(GROUND, 37, 3), tap(GROUND, 20, 22));
        LocationSolver.Result result = solve(taps, readings(taps, 3, -30, GROUND, 20, -2));

        assertTrue(result.estimate().y() < 3);
        assertTrue(error(result.estimate(), 20, -2) < 5);
        assertFalse(result.positionOutsideOfTaps());
    }

    @Test
    public void testDistanceOfASourceOfUsualStrength() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        double truth = Math.hypot(52 - 20, 2 - 12.5);

        LocationSolver.Distance usual = solve(taps, readings(taps, 3, -30, GROUND, 52, 2)).direction().distance();
        assertEquals(usual.usual(), truth, 5);
        assertTrue(usual.nearest() < usual.usual() && usual.usual() < usual.farthest());
        assertEquals(usual.farthest() / usual.nearest(), 3.4, 0.7);

        LocationSolver.Distance strong = solve(taps, readings(taps, 3, -24, GROUND, 52, 2)).direction().distance();
        assertTrue(strong.usual() < usual.usual() - 5);
        assertTrue(strong.farthest() > truth - 3);
    }

    @Test
    public void testDistanceIsNotNearerThanThePosition() {
        List<LocationSolver.TapPosition> taps = List.of(tap(GROUND, 12, 6), tap(GROUND, 26, 6), tap(GROUND, 26, 18),
                tap(GROUND, 19, 12));
        LocationSolver.Result result = solve(taps, readings(taps, 3, -12, GROUND, 34, 12));

        assertNotNull(result.direction());
        double position = Math.hypot(result.estimate().x() - 64.0 / 3, result.estimate().y() - 10);
        assertTrue(result.direction().distance().nearest() >= position - 0.3);
        assertTrue(result.direction().distance().usual() >= result.direction().distance().nearest());
    }

    @Test
    public void testAccessPointThatWouldHaveToBeWeakIsToldSo() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);

        assertFalse(solve(taps, readings(taps, 5, -30, GROUND, 14, 9)).senderWeakerThanUsual());
        assertFalse(solve(taps, readings(taps, 5, -38, GROUND, 14, 9)).senderWeakerThanUsual());

        LocationSolver.Result weak = solve(taps, readings(taps, 5, -46, GROUND, 14, 9));
        assertTrue(weak.senderWeakerThanUsual());
        assertFalse(weak.positionOutsideOfTaps());
        assertTrue(error(weak.estimate(), 14, 9) < 1.5);
    }

    private static LocationSolver.KnownSource known(List<LocationSolver.TapPosition> taps, double power, double x, double y) {
        Map<UUID, Double> signalStrengths = Maps.newHashMap();
        taps.forEach(tap -> signalStrengths.put(tap.uuid(), strength(tap, power, GROUND, x, y)));

        return new LocationSolver.KnownSource(GROUND, x, y, signalStrengths);
    }

    @Test
    public void testAccessPointsOfUsualStrengthGiveNoOffset() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        List<LocationSolver.KnownSource> known = List.of(known(taps, -22, 10, 8), known(taps, -22, 30, 15),
                known(taps, -22, 20, 20));

        assertEquals(LocationSolver.accessPointStrengthOffset(FLOORS, taps, known), 0, 0.01);
        assertEquals(LocationSolver.accessPointStrengthOffset(FLOORS, taps, List.of()), 0, 0.0);
    }

    @Test
    public void testOffsetFollowsTheKnownAccessPointsAndIsDrawnTowardsZero() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);

        // Ten that appear 10 dB weaker count for ten of twelve.
        List<LocationSolver.KnownSource> many = Lists.newArrayList();
        for (int i = 0; i < 10; i++) {
            many.add(known(taps, -32, 4 + 3 * i, 5 + 1.5 * i));
        }
        assertEquals(LocationSolver.accessPointStrengthOffset(FLOORS, taps, many), -10 * 10.0 / 12, 0.01);

        assertEquals(LocationSolver.accessPointStrengthOffset(FLOORS, taps, List.of(known(taps, -32, 10, 8))), -10.0 / 3, 0.01);
        List<LocationSolver.KnownSource> withOutlier = List.of(known(taps, -22, 10, 8), known(taps, -22, 30, 15),
                known(taps, -60, 20, 20));
        assertEquals(LocationSolver.accessPointStrengthOffset(FLOORS, taps, withOutlier), 0, 0.01);

        List<LocationSolver.KnownSource> extreme = Lists.newArrayList();
        for (int i = 0; i < 30; i++) {
            extreme.add(known(taps, -70, 4 + i, 5 + 0.5 * i));
        }
        assertEquals(LocationSolver.accessPointStrengthOffset(FLOORS, taps, extreme), -15, 0.0);
    }

    @Test
    public void testOffsetLeavesOutWhatItCannotUse() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        LocationSolver.KnownSource elsewhere = new LocationSolver.KnownSource(UUID.randomUUID(), 10, 8,
                Map.of(taps.get(0).uuid(), -90.0));
        LocationSolver.KnownSource unheard = new LocationSolver.KnownSource(GROUND, 10, 8, Map.of(UUID.randomUUID(), -90.0));
        LocationSolver.KnownSource broken = new LocationSolver.KnownSource(GROUND, 10, 8, Map.of(taps.get(0).uuid(), Double.NaN));

        assertEquals(LocationSolver.accessPointStrengthOffset(FLOORS, taps, List.of(elsewhere, unheard, broken)), 0, 0.0);
    }

    @Test
    public void testReadingsAndSourceShiftedByTheSameAmountGiveTheSameResult() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        LocationSolver.Result usual = solve(taps, readings(taps, 5, -46, GROUND, 14, 9));
        LocationSolver.Result lower = new LocationSolver().solve(FLOORS, taps, readings(taps, 5, -56, GROUND, 14, 9),
                LocationSolver.Source.ACCESS_POINT.shiftedBy(-10), null);

        assertTrue(usual.senderWeakerThanUsual());
        assertTrue(lower.senderWeakerThanUsual());
        assertEquals(lower.estimate().x(), usual.estimate().x(), 0.01);
        assertEquals(lower.estimate().y(), usual.estimate().y(), 0.01);
        assertEquals(lower.estimate().accuracy(), usual.estimate().accuracy(), 0.01);
        assertEquals(lower.estimate().referencePower(), usual.estimate().referencePower() - 10, 0.01);

        assertFalse(new LocationSolver().solve(FLOORS, taps, readings(taps, 5, -46, GROUND, 14, 9),
                LocationSolver.Source.ACCESS_POINT.shiftedBy(-10), null).senderWeakerThanUsual());
    }

    private static LocationSolver.KnownSource knownWithExponent(List<LocationSolver.TapPosition> taps, double exponent,
                                                                double power, double x, double y, double[] off) {
        Map<UUID, Double> signalStrengths = Maps.newHashMap();
        for (int i = 0; i < taps.size(); i++) {
            LocationSolver.TapPosition tap = taps.get(i);
            int tapFloor = FLOOR_IDS.indexOf(tap.floorId());
            double dz = 1.0 - (tapFloor * FLOOR_HEIGHT + 2.0);
            double distance = Math.max(1, Math.sqrt(Math.pow(x - tap.x(), 2) + Math.pow(y - tap.y(), 2) + dz * dz));
            signalStrengths.put(tap.uuid(), power - 10 * exponent * Math.log10(distance) - 15.0 * tapFloor
                    + (off == null ? 0 : off[i % off.length]));
        }

        return new LocationSolver.KnownSource(GROUND, x, y, signalStrengths);
    }

    @Test
    public void testPathLossExponentIsFoundFromKnownSourcesOfAnyStrength() {
        List<LocationSolver.TapPosition> taps = Lists.newArrayList(corners(GROUND));
        taps.add(tap(MIDDLE, 20, 12));

        for (double exponent : new double[]{2.2, 3.0, 3.8}) {
            LocationSolver.ExponentEstimate estimate = LocationSolver.pathLossExponent(FLOORS, GROUND, taps, List.of(
                    knownWithExponent(taps, exponent, -18, 8, 6, null),
                    knownWithExponent(taps, exponent, -35, 30, 17, null)));

            assertEquals(estimate.finding(), LocationSolver.ExponentFinding.FOUND);
            assertEquals(estimate.pairs(), 10);
            assertEquals(estimate.exponent(), exponent, 0.01);
            assertEquals(estimate.uncertainty(), 0, 0.01);
            assertEquals(estimate.places(), 2);
            assertEquals(estimate.taps(), 5);
        }
    }

    @Test
    public void testPathLossExponentTellsWhatItMayBeOffBy() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        double[] off = {4, -5, 3, -2}, otherWay = {-3, 5, -4, 2};
        LocationSolver.ExponentEstimate estimate = LocationSolver.pathLossExponent(FLOORS, GROUND, taps, List.of(
                knownWithExponent(taps, 3.0, -22, 8, 6, off),
                knownWithExponent(taps, 3.0, -22, 30, 17, otherWay)));

        assertEquals(estimate.finding(), LocationSolver.ExponentFinding.FOUND);
        assertTrue(estimate.uncertainty() > 0.2, "uncertainty " + estimate.uncertainty());
        assertTrue(Math.abs(estimate.exponent() - 3.0) < 3 * estimate.uncertainty(), "exponent " + estimate.exponent());

        List<LocationSolver.KnownSource> repeated = Lists.newArrayList();
        for (int i = 0; i < 8; i++) {
            repeated.add(knownWithExponent(taps, 3.0, -22 - i, 8, 6, off));
            repeated.add(knownWithExponent(taps, 3.0, -22 - i, 30, 17, otherWay));
        }
        LocationSolver.ExponentEstimate many = LocationSolver.pathLossExponent(FLOORS, GROUND, taps, repeated);
        assertEquals(many.finding(), LocationSolver.ExponentFinding.FOUND);
        assertEquals(many.exponent(), estimate.exponent(), 0.01);
        assertTrue(many.uncertainty() > estimate.uncertainty() * 0.7, many.uncertainty() + " of " + estimate.uncertainty());
    }

    @Test
    public void testTapsNextToASourceAreLeftOutOfThePathLossExponent() {
        List<LocationSolver.TapPosition> taps = Lists.newArrayList(corners(GROUND));
        LocationSolver.TapPosition near = tap(GROUND, 9, 7);
        taps.add(near);

        LocationSolver.KnownSource first = knownWithExponent(taps, 3.0, -22, 8, 6, null);
        Map<UUID, Double> signalStrengths = Maps.newHashMap(first.signalStrengths());
        signalStrengths.put(near.uuid(), signalStrengths.get(near.uuid()) - 20);

        LocationSolver.ExponentEstimate estimate = LocationSolver.pathLossExponent(FLOORS, GROUND, taps, List.of(
                new LocationSolver.KnownSource(GROUND, 8, 6, signalStrengths),
                knownWithExponent(taps, 3.0, -22, 30, 17, null)));

        assertEquals(estimate.finding(), LocationSolver.ExponentFinding.FOUND);
        assertEquals(estimate.exponent(), 3.0, 0.01);
        assertEquals(estimate.taps(), 5);
        assertEquals(estimate.pairs(), 9);
    }

    @Test
    public void testNoPathLossExponentFromTooLittle() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        List<LocationSolver.KnownSource> two = List.of(
                knownWithExponent(taps, 3.0, -22, 8, 6, null), knownWithExponent(taps, 3.0, -22, 30, 17, null));

        LocationSolver.ExponentEstimate few = LocationSolver.pathLossExponent(FLOORS, GROUND, taps, List.of(two.get(0)));
        assertEquals(few.finding(), LocationSolver.ExponentFinding.TOO_FEW_PAIRS);
        assertEquals(few.pairs(), 4);

        assertEquals(LocationSolver.pathLossExponent(FLOORS, MIDDLE, taps, two).finding(), LocationSolver.ExponentFinding.NO_SOURCES);
        assertEquals(LocationSolver.pathLossExponent(FLOORS, GROUND, taps, List.of()).finding(), LocationSolver.ExponentFinding.NO_SOURCES);
        assertEquals(LocationSolver.pathLossExponent(FLOORS, UUID.randomUUID(), taps, two).finding(), LocationSolver.ExponentFinding.NO_SOURCES);

        assertEquals(LocationSolver.pathLossExponent(FLOORS, GROUND, List.of(), two).finding(), LocationSolver.ExponentFinding.TOO_FEW_PAIRS);

        LocationSolver.ExponentEstimate scattered = LocationSolver.pathLossExponent(FLOORS, GROUND, taps, List.of(
                knownWithExponent(taps, 3.0, -22, 8, 6, new double[]{25, -30, 20, -22}),
                knownWithExponent(taps, 3.0, -22, 30, 17, new double[]{-28, 24, -19, 27})));
        assertEquals(scattered.finding(), LocationSolver.ExponentFinding.NOT_CLEAR);
        assertEquals(scattered.pairs(), 8);

        assertEquals(LocationSolver.pathLossExponent(FLOORS, GROUND, taps, List.of(
                knownWithExponent(taps, 0.5, -22, 8, 6, null), knownWithExponent(taps, 0.5, -22, 30, 17, null))).finding(),
                LocationSolver.ExponentFinding.NOT_CLEAR);
    }

    @Test
    public void testClientsAreNotToldToBeWeak() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        LocationSolver.Result result = new LocationSolver().solve(FLOORS, taps, readings(taps, 5, -55, GROUND, 14, 9),
                LocationSolver.Source.CLIENT, null);

        assertNotNull(result.estimate());
        assertFalse(result.senderWeakerThanUsual());
    }

    @Test
    public void testNoDirectionWithoutASideToTellItFrom() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        assertNull(solve(taps, readings(taps, 3, -30, GROUND, 20, 12.5)).direction());

        List<LocationSolver.TapPosition> two = List.of(tap(GROUND, 3, 3), tap(GROUND, 37, 22));
        assertNull(solve(two, readings(two, 3, -30, GROUND, 10, 8)).direction());

        List<LocationSolver.TapPosition> line = List.of(tap(GROUND, 5, 10), tap(GROUND, 20, 10), tap(GROUND, 35, 10));
        assertNull(solve(line, readings(line, 3, -30, GROUND, 20, 18)).direction());

        assertNull(solve(taps, List.of()).direction());
    }

    @Test
    public void testSourceIsFoundWhereverItIsOnTheFloor() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        java.util.Random random = new java.util.Random(5);
        int far = 0;
        for (int i = 0; i < 200; i++) {
            double x = 1 + random.nextDouble() * (WIDTH - 2), y = 1 + random.nextDouble() * (DEPTH - 2);
            LocationSolver.Position estimate = solve(taps, readings(taps, 1, -20 - random.nextDouble() * 25, GROUND, x, y)).estimate();
            assertNotNull(estimate);
            if (error(estimate, x, y) > 3) {
                far++;
            }
        }

        assertTrue(far <= 10, far + " of 200 are off by more than 3 meters");
    }

    @Test
    public void testReadingsOfATapInABucketAreAveraged() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        List<LocationSolver.Reading> once = readings(taps, 1, -30, GROUND, 12, 15);

        List<LocationSolver.Reading> twice = Lists.newArrayList();
        for (LocationSolver.Reading reading : once) {
            twice.add(new LocationSolver.Reading(reading.bucket(), reading.tapUuid(), reading.signalStrength() - 4));
            twice.add(new LocationSolver.Reading(reading.bucket(), reading.tapUuid(), reading.signalStrength() + 4));
        }

        LocationSolver.Position a = solve(taps, once).estimate(), b = solve(taps, twice).estimate();
        assertNotNull(a);
        assertNotNull(b);
        assertEquals(b.x(), a.x(), 0.01);
        assertEquals(b.y(), a.y(), 0.01);
        assertEquals(b.taps(), 4);
    }

    @Test
    public void testPositionOfTheTimeRangeIsNotMovedByAFewBucketsThatAreOff() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        List<LocationSolver.Reading> readings = readings(taps, 9, -30, GROUND, 10, 10);
        for (int bucket = 100; bucket < 103; bucket++) {
            for (LocationSolver.TapPosition tap : taps) {
                readings.add(new LocationSolver.Reading(new DateTime(60_000L * bucket), tap.uuid(),
                        strength(tap, -30, GROUND, 34, 20)));
            }
        }

        LocationSolver.Result result = solve(taps, readings);
        assertEquals(result.positions().size(), 12);
        assertNotNull(result.estimate());
        assertTrue(error(result.estimate(), 10, 10) < 2, "off by " + error(result.estimate(), 10, 10));
    }

    @Test
    public void testReadingsThatCannotBeUsedAreLeftOut() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        List<LocationSolver.Reading> readings = readings(taps, 2, -30, GROUND, 20, 12);
        readings.add(new LocationSolver.Reading(new DateTime(0), UUID.randomUUID(), -40));
        readings.add(new LocationSolver.Reading(new DateTime(0), taps.get(0).uuid(), Double.NaN));

        LocationSolver.Result result = solve(taps, readings);
        assertNotNull(result.estimate());
        assertEquals(result.taps().size(), 4);
        assertTrue(error(result.estimate(), 20, 12) < 1.5);

        LocationSolver.Result nothing = solve(taps, List.of());
        assertNull(nothing.estimate());
        assertNull(nothing.likelyFloor());
        assertTrue(nothing.likelihood().isEmpty());
        assertTrue(nothing.taps().isEmpty());

        List<LocationSolver.TapPosition> elsewhere = List.of(tap(UUID.randomUUID(), 1, 1));
        assertNull(solve(elsewhere, readings(elsewhere, 1, -30, GROUND, 20, 12)).likelyFloor());
    }

    @Test
    public void testTapsInALineTellNoPosition() {
        List<LocationSolver.TapPosition> line = List.of(tap(GROUND, 5, 10), tap(GROUND, 20, 10), tap(GROUND, 35, 10),
                tap(GROUND, 12, 10), tap(GROUND, 28, 10));
        LocationSolver.Result result = solve(line, readings(line, 3, -30, GROUND, 20, 18));

        assertNull(result.estimate());
        assertTrue(result.likelihood().isEmpty());
        assertEquals(result.taps().size(), 5);

        List<LocationSolver.TapPosition> withOne = Lists.newArrayList(line);
        withOne.add(tap(GROUND, 20, 22));
        assertNotNull(solve(withOne, readings(withOne, 3, -30, GROUND, 20, 18)).estimate());
    }

    @Test
    public void testPositionOutsideOfManyTapsIsNotHeldBack() {
        List<LocationSolver.TapPosition> taps = List.of(tap(GROUND, 12, 6), tap(GROUND, 26, 6), tap(GROUND, 26, 18),
                tap(GROUND, 12, 18), tap(GROUND, 19, 12), tap(GROUND, 26, 12));
        LocationSolver.Result result = solve(taps, readings(taps, 3, -12, GROUND, 34, 12));

        assertEquals(result.estimate().taps(), 6);
        assertFalse(result.positionOutsideOfTaps());
    }

    @Test
    public void testReadingsThatFitNoPositionDoNotFail() {
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        List<LocationSolver.Reading> impossible = Lists.newArrayList();
        for (LocationSolver.TapPosition tap : taps) {
            impossible.add(new LocationSolver.Reading(new DateTime(0), tap.uuid(), -5));
        }
        impossible.add(new LocationSolver.Reading(new DateTime(60_000), taps.get(0).uuid(), -120));
        impossible.add(new LocationSolver.Reading(new DateTime(60_000), taps.get(1).uuid(), 20));
        impossible.add(new LocationSolver.Reading(new DateTime(60_000), taps.get(2).uuid(), -120));

        LocationSolver.Result off = solve(taps, impossible);
        assertEquals(off.positions().size(), 2);
        off.positions().values().forEach(position -> {
            assertTrue(Double.isFinite(position.x()) && Double.isFinite(position.y()));
            assertTrue(Double.isFinite(position.accuracy()) && position.accuracy() > 0);
        });
    }

    @Test
    public void testFloorWithNothingDrawnIsSearchedAroundItsTaps() {
        List<LocationSolver.Floor> floors = List.of(new LocationSolver.Floor(GROUND, 0, 3.0, null, List.of()));
        List<LocationSolver.TapPosition> taps = corners(GROUND);
        LocationSolver.Result result = new LocationSolver().solve(floors, taps, readings(taps, 2, -30, GROUND, 15, 9),
                LocationSolver.Source.ACCESS_POINT, null);

        assertNotNull(result.estimate());
        assertTrue(error(result.estimate(), 15, 9) < 1.5);
        assertTrue(result.estimate().insidePlan());
    }

    @Test
    public void testADayOfMinutesIsSolvedInTime() {
        List<LocationSolver.TapPosition> taps = Lists.newArrayList(corners(GROUND));
        taps.addAll(corners(MIDDLE));

        long started = System.currentTimeMillis();
        LocationSolver.Result result = solve(taps, readings(taps, 1440, -30, MIDDLE, 22, 11));

        assertEquals(result.positions().size(), 1440);
        assertTrue(System.currentTimeMillis() - started < 10_000, "took " + (System.currentTimeMillis() - started) + " ms");
    }

}
