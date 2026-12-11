package app.nzyme.core.dot11.trilateration;

import app.nzyme.core.floorplans.FloorPlans;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import jakarta.annotation.Nullable;
import org.joda.time.DateTime;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

public class LocationSolver {

    public static final int MINIMUM_TAPS_FOR_POSITION = 3;

    private static final double SHADOWING_DEVIATION_DB = 6.0;
    private static final double FLOOR_ATTENUATION_DB = 15.0;
    private static final double TAP_HEIGHT_METERS = 2.0;
    private static final double SOURCE_HEIGHT_METERS = 1.0;
    private static final double MINIMUM_DISTANCE_METERS = 1.0;

    private static final int MAXIMUM_CELLS = 6000;
    private static final int MAXIMUM_CANDIDATE_FLOORS = 7;
    private static final double MINIMUM_CELL_SIZE_METERS = 0.5;
    private static final double REFINEMENT_PRECISION_METERS = 0.05;
    private static final double MINIMUM_REPORTED_LIKELIHOOD = 0.01;
    private static final double OUTSIDE_OF_PLAN_THRESHOLD_PERCENT = 66;

    private static final double DIRECTION_LIKELIHOOD_SHARE = 0.25;

    private static final double MAXIMUM_DIRECTION_DEVIATION_DEGREES = 30;

    /*
     * Taps on a circle, as three always are and four at the corners of a floor, have two positions that fit their
     * readings equally well: one inside of the circle and one outside. The one farther away needs the stronger
     * sender, and this cost takes the nearer one.
     */
    private static final double STRONGER_SENDER_COST_PER_DB = 0.2;

    private static final double ACCURACY_LIKELIHOOD_SHARE = 0.36;
    private static final double ACCURACY_LIKELIHOOD_SHARE_PER_TAP = 0.0055;
    private static final double MAXIMUM_ACCURACY_LIKELIHOOD_SHARE = 0.6;

    private static final int TAPS_OF_AN_AMBIGUOUS_POSITION = 4;

    private static final double USUAL_SENDER_DEVIATION_DB = 8.0;
    // What taps record of an access point at one meter, as measured. Not the middle of Source.ACCESS_POINT.
    private static final double ACCESS_POINT_AT_ITS_PLACE_DBM = -22.0;
    private static final double KNOWN_SOURCES_OF_USUAL_STRENGTH = 2;
    private static final double MAXIMUM_SENDER_STRENGTH_OFFSET_DB = 15.0;

    public static final int MINIMUM_PAIRS_FOR_EXPONENT = 6;

    // A place that is drawn a meter off changes a short distance by half, so taps next to a source are left out.
    public static final double SHORTEST_DISTANCE_FOR_EXPONENT_METERS = 3.0;
    private static final double MAXIMUM_EXPONENT_UNCERTAINTY = 1.0;
    private static final double LOWEST_ESTIMATED_EXPONENT = 1.5;
    private static final double HIGHEST_ESTIMATED_EXPONENT = 6.0;
    private static final double MAXIMUM_DISTANCE_METERS = 300.0;
    private static final double DISTANCE_STEP_METERS = 0.25;

    // A sender below weakReferencePower is reported as weaker than usual. At the weakest, none is.
    public record Source(double weakestReferencePower, double strongestReferencePower, double weakReferencePower) {
        public static final Source ACCESS_POINT = new Source(-50, -10, -40);
        public static final Source CLIENT = new Source(-58, -18, -58);
        public static final Source BLUETOOTH_DEVICE = new Source(-78, -38, -78);

        public double usualReferencePower() {
            return (weakestReferencePower + strongestReferencePower) / 2;
        }

        public Source shiftedBy(double offset) {
            return new Source(weakestReferencePower + offset, strongestReferencePower + offset,
                    weakReferencePower + offset);
        }
    }

    public record KnownSource(UUID floorId, double x, double y, Map<UUID, Double> signalStrengths) { }

    // Floors are passed from the lowest to the highest. Without areas, the bounds are the plan.
    public record Floor(UUID id, double elevation, double pathLossExponent, FloorPlans.Bounds bounds,
                        List<List<double[]>> areas) { }

    public record TapPosition(UUID uuid, UUID floorId, double x, double y) { }

    public record Reading(DateTime bucket, UUID tapUuid, double signalStrength) { }

    public record Position(UUID floorId, double x, double y, double accuracy, boolean insidePlan,
                           double referencePower, int taps) { }

    public record Cell(double x, double y, double likelihood) { }

    public record FloorLikelihood(UUID floorId, double cellSize, double share, List<Cell> cells) { }

    public record TapSummary(UUID uuid, double signalStrength, int buckets) { }

    // Degrees clockwise from the upper edge of the floor plans, seen from the center of the taps that recorded it.
    public record Direction(double degrees, double deviation, Distance distance) { }

    public record Distance(double usual, double nearest, double farthest) { }

    public record Result(Map<DateTime, Position> positions,
                         @Nullable Position estimate,
                         @Nullable UUID likelyFloor,
                         List<FloorLikelihood> likelihood,
                         List<TapSummary> taps,
                         int buckets,
                         double outsideOfPlanPercentage,
                         boolean outsideOfPlan,
                         @Nullable Direction direction,
                         boolean positionOutsideOfTaps,
                         boolean senderWeakerThanUsual) { }

    public static double accessPointStrengthOffset(List<Floor> floors, Collection<TapPosition> taps,
                                                   Collection<KnownSource> known) {
        Map<UUID, Integer> floorIndex = Maps.newHashMap();
        for (int i = 0; i < floors.size(); i++) {
            floorIndex.put(floors.get(i).id(), i);
        }

        List<Double> strengths = Lists.newArrayList();
        for (KnownSource knownSource : known) {
            Integer floor = floorIndex.get(knownSource.floorId());
            if (floor == null) {
                continue;
            }

            List<Double> atOneMeter = Lists.newArrayList();
            for (TapPosition tap : taps) {
                Double signalStrength = knownSource.signalStrengths().get(tap.uuid());
                Integer tapFloor = floorIndex.get(tap.floorId());
                if (signalStrength != null && tapFloor != null && Double.isFinite(signalStrength)) {
                    atOneMeter.add(signalStrength + loss(floors, tapFloor, tap, floor, knownSource.x(), knownSource.y()));
                }
            }

            if (!atOneMeter.isEmpty()) {
                strengths.add(median(atOneMeter));
            }
        }

        if (strengths.isEmpty()) {
            return 0;
        }

        double offset = (median(strengths) - ACCESS_POINT_AT_ITS_PLACE_DBM)
                * strengths.size() / (strengths.size() + KNOWN_SOURCES_OF_USUAL_STRENGTH);

        return Math.max(-MAXIMUM_SENDER_STRENGTH_OFFSET_DB, Math.min(MAXIMUM_SENDER_STRENGTH_OFFSET_DB, offset));
    }

    public record ExponentEstimate(ExponentFinding finding, double exponent, double uncertainty, int places, int taps,
                                   int pairs) {

        public static ExponentEstimate none(ExponentFinding finding, int pairs) {
            return new ExponentEstimate(finding, Double.NaN, Double.NaN, 0, 0, pairs);
        }

    }

    public enum ExponentFinding {
        FOUND,
        NO_SOURCES,
        TOO_FEW_PAIRS,
        NOT_CLEAR
    }

    public static ExponentEstimate pathLossExponent(List<Floor> floors, UUID floorId, Collection<TapPosition> taps,
                                                    Collection<KnownSource> known) {
        Map<UUID, Integer> floorIndex = Maps.newHashMap();
        for (int i = 0; i < floors.size(); i++) {
            floorIndex.put(floors.get(i).id(), i);
        }

        Integer floor = floorIndex.get(floorId);
        if (floor == null || known.stream().noneMatch(knownSource -> floorId.equals(knownSource.floorId()))) {
            return ExponentEstimate.none(ExponentFinding.NO_SOURCES, 0);
        }

        List<List<double[]>> sources = Lists.newArrayList();
        Map<String, Map<UUID, Double>> places = Maps.newHashMap();
        int readings = 0;
        for (KnownSource knownSource : known) {
            if (!floorId.equals(knownSource.floorId())) {
                continue;
            }

            Map<UUID, double[]> points = Maps.newHashMap();
            for (TapPosition tap : taps) {
                Double signalStrength = knownSource.signalStrengths().get(tap.uuid());
                Integer tapFloor = floorIndex.get(tap.floorId());
                if (signalStrength == null || tapFloor == null || !Double.isFinite(signalStrength)) {
                    continue;
                }

                double distance = distance(floors, tapFloor, tap, floor, knownSource.x(), knownSource.y());
                if (distance >= SHORTEST_DISTANCE_FOR_EXPONENT_METERS) {
                    points.put(tap.uuid(), new double[]{
                            10.0 * Math.log10(distance),
                            signalStrength + FLOOR_ATTENUATION_DB * Math.abs(floor - tapFloor)
                    });
                }
            }

            if (points.size() < 2) {
                continue;
            }

            double meanDistance = points.values().stream().mapToDouble(point -> point[0]).average().orElseThrow();
            double meanStrength = points.values().stream().mapToDouble(point -> point[1]).average().orElseThrow();
            Map<UUID, Double> place = places.computeIfAbsent(knownSource.x() + "/" + knownSource.y(), k -> Maps.newHashMap());
            List<double[]> centered = Lists.newArrayList();
            points.forEach((tap, point) -> {
                centered.add(new double[]{point[0] - meanDistance, point[1] - meanStrength});
                place.put(tap, point[0]);
            });

            sources.add(centered);
            readings += centered.size();
        }

        double spread = 0, together = 0;
        for (List<double[]> source : sources) {
            for (double[] point : source) {
                spread += point[0] * point[0];
                together += point[0] * point[1];
            }
        }

        int pairs = 0;
        double spreadOfPairs = 0;
        Set<UUID> tapsOfPairs = Sets.newHashSet();
        for (Map<UUID, Double> place : places.values()) {
            double mean = place.values().stream().mapToDouble(Double::doubleValue).average().orElseThrow();
            for (double distance : place.values()) {
                spreadOfPairs += Math.pow(distance - mean, 2);
            }

            pairs += place.size();
            tapsOfPairs.addAll(place.keySet());
        }

        int freedom = readings - sources.size() - 1;
        if (pairs < MINIMUM_PAIRS_FOR_EXPONENT || freedom < 1) {
            return ExponentEstimate.none(ExponentFinding.TOO_FEW_PAIRS, pairs);
        }

        if (spread <= 0 || spreadOfPairs <= 0) {
            return ExponentEstimate.none(ExponentFinding.NOT_CLEAR, pairs);
        }

        double exponent = -together / spread;
        double off = 0;
        for (List<double[]> source : sources) {
            for (double[] point : source) {
                off += Math.pow(point[1] + exponent * point[0], 2);
            }
        }

        // The BSSIDs of one access point are no independent readings, so this follows the pairs of places and taps.
        double uncertainty = Math.sqrt(off / freedom / spreadOfPairs);
        if (exponent < LOWEST_ESTIMATED_EXPONENT || exponent > HIGHEST_ESTIMATED_EXPONENT
                || uncertainty > MAXIMUM_EXPONENT_UNCERTAINTY) {
            return ExponentEstimate.none(ExponentFinding.NOT_CLEAR, pairs);
        }

        return new ExponentEstimate(ExponentFinding.FOUND, exponent, uncertainty, places.size(), tapsOfPairs.size(), pairs);
    }

    private static double median(List<Double> values) {
        double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        int middle = sorted.length / 2;

        return sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
    }

    private record TapArea(List<double[]> corners, double centerX, double centerY, double[] circle) { }

    private record Grid(double[] x, double[] y, int[] floor, double cellSize, double[][] boxes) { }

    public Result solve(List<Floor> floors, List<TapPosition> taps, List<Reading> readings, Source source,
                        @Nullable UUID onlyFloor) {
        Map<UUID, Integer> floorIndex = Maps.newHashMap();
        for (int i = 0; i < floors.size(); i++) {
            floorIndex.put(floors.get(i).id(), i);
        }

        Map<UUID, TapPosition> placed = Maps.newHashMap();
        for (TapPosition tap : taps) {
            if (floorIndex.containsKey(tap.floorId()) && Double.isFinite(tap.x()) && Double.isFinite(tap.y())) {
                placed.put(tap.uuid(), tap);
            }
        }

        Map<DateTime, Map<UUID, double[]>> buckets = new TreeMap<>();
        Map<UUID, double[]> totals = Maps.newTreeMap();
        for (Reading reading : readings) {
            if (!placed.containsKey(reading.tapUuid()) || !Double.isFinite(reading.signalStrength())) {
                continue;
            }

            double[] sum = buckets.computeIfAbsent(reading.bucket(), k -> Maps.newHashMap())
                    .computeIfAbsent(reading.tapUuid(), k -> new double[2]);
            sum[0] += reading.signalStrength();
            sum[1]++;
        }

        for (Map<UUID, double[]> bucket : buckets.values()) {
            for (Map.Entry<UUID, double[]> tap : bucket.entrySet()) {
                double[] total = totals.computeIfAbsent(tap.getKey(), k -> new double[2]);
                total[0] += tap.getValue()[0] / tap.getValue()[1];
                total[1]++;
            }
        }

        List<TapSummary> summaries = Lists.newArrayList();
        totals.forEach((uuid, total) -> summaries.add(new TapSummary(uuid, total[0] / total[1], (int) total[1])));
        summaries.sort(Comparator.comparingDouble(TapSummary::signalStrength).reversed());

        if (summaries.isEmpty() || (onlyFloor != null && !floorIndex.containsKey(onlyFloor))) {
            return new Result(Map.of(), null, null, List.of(), summaries, buckets.size(), 0, false, null, false, false);
        }

        List<UUID> heard = Lists.newArrayList(totals.keySet());
        Map<UUID, Integer> heardIndex = Maps.newHashMap();
        for (int i = 0; i < heard.size(); i++) {
            heardIndex.put(heard.get(i), i);
        }

        if (buckets.values().stream()
                .noneMatch(bucket -> tellAPosition(bucket.keySet(), placed))) {
            UUID floor = onlyFloor == null ? placed.get(summaries.get(0).uuid()).floorId() : onlyFloor;
            return new Result(Map.of(), null, floor, List.of(), summaries, buckets.size(), 0, false, null, false, false);
        }

        int[] candidates = candidateFloors(floors, floorIndex, placed, summaries, onlyFloor);
        Grid grid = grid(floors, candidates, placed.values(), floorIndex);
        int cells = grid.x().length;

        double[][] loss = new double[heard.size()][cells];
        for (int t = 0; t < heard.size(); t++) {
            TapPosition tap = placed.get(heard.get(t));
            for (int c = 0; c < cells; c++) {
                loss[t][c] = loss(floors, floorIndex.get(tap.floorId()), tap, candidates[grid.floor()[c]],
                        grid.x()[c], grid.y()[c]);
            }
        }

        double measurementWeight = 1.0 / (SHADOWING_DEVIATION_DB * SHADOWING_DEVIATION_DB);

        double[] aggregate = new double[cells];
        double[] cost = new double[cells];
        Map<DateTime, Position> positions = new TreeMap<>();

        for (Map.Entry<DateTime, Map<UUID, double[]>> bucket : buckets.entrySet()) {
            if (!tellAPosition(bucket.getValue().keySet(), placed)) {
                continue;
            }

            int count = bucket.getValue().size();
            int[] tapOf = new int[count];
            double[] strength = new double[count];
            int n = 0;
            for (Map.Entry<UUID, double[]> tap : bucket.getValue().entrySet()) {
                tapOf[n] = heardIndex.get(tap.getKey());
                strength[n] = tap.getValue()[0] / tap.getValue()[1];
                n++;
            }

            int best = 0;
            for (int c = 0; c < cells; c++) {
                double sum = 0, squares = 0;
                for (int i = 0; i < count; i++) {
                    double level = strength[i] + loss[tapOf[i]][c];
                    sum += level;
                    squares += level * level;
                }

                cost[c] = cost(sum, squares, count, source, measurementWeight);
                if (cost[c] < cost[best]) {
                    best = c;
                }
            }

            double total = 0;
            for (int c = 0; c < cells; c++) {
                double delta = cost[c] - cost[best];
                cost[c] = delta > 60 ? 0 : Math.exp(-delta / 2);
                total += cost[c];
            }

            for (int c = 0; c < cells; c++) {
                aggregate[c] += cost[c] / total;
            }

            int floor = candidates[grid.floor()[best]];
            double[] box = grid.boxes()[grid.floor()[best]];
            TapPosition[] tapsOfBucket = new TapPosition[count];
            for (int i = 0; i < count; i++) {
                tapsOfBucket[i] = placed.get(heard.get(tapOf[i]));
            }

            double[] refined = refine(floors, floorIndex, floor, box, grid.x()[best], grid.y()[best], grid.cellSize(),
                    tapsOfBucket, strength, source, measurementWeight);

            positions.put(bucket.getKey(), new Position(
                    floors.get(floor).id(),
                    refined[0],
                    refined[1],
                    accuracy(grid, cost, total, refined[0], refined[1], count),
                    insidePlan(floors.get(floor), refined[0], refined[1]),
                    refined[2],
                    count
            ));
        }

        double[] shares = new double[candidates.length];
        double highest = 0;
        for (int c = 0; c < cells; c++) {
            shares[grid.floor()[c]] += aggregate[c] / positions.size();
            highest = Math.max(highest, aggregate[c]);
        }

        List<FloorLikelihood> likelihood = Lists.newArrayList();
        for (int f = 0; f < candidates.length; f++) {
            List<Cell> floorCells = Lists.newArrayList();
            for (int c = 0; c < cells; c++) {
                if (grid.floor()[c] == f && aggregate[c] / highest >= MINIMUM_REPORTED_LIKELIHOOD) {
                    floorCells.add(new Cell(grid.x()[c], grid.y()[c], aggregate[c] / highest));
                }
            }

            likelihood.add(new FloorLikelihood(floors.get(candidates[f]).id(), grid.cellSize(), shares[f], floorCells));
        }

        Position estimate = estimate(floors, floorIndex, positions);
        TapArea tapArea = tapArea(heard.stream().map(placed::get).toList());
        long outside = positions.values().stream().filter(position -> !position.insidePlan()).count();
        double outsidePercentage = positions.isEmpty() ? 0 : outside * 100.0 / positions.size();

        return new Result(
                positions,
                estimate,
                estimate.floorId(),
                likelihood,
                summaries,
                buckets.size(),
                outsidePercentage,
                outsidePercentage > OUTSIDE_OF_PLAN_THRESHOLD_PERCENT,
                tapArea == null ? null : direction(tapArea, grid, aggregate, estimate, floors, floorIndex,
                        heard.stream().map(placed::get).toList(), totals, source),
                tapArea != null && estimate.taps() <= TAPS_OF_AN_AMBIGUOUS_POSITION
                        && Math.hypot(estimate.x() - tapArea.circle()[0], estimate.y() - tapArea.circle()[1])
                        > tapArea.circle()[2],
                estimate.referencePower() < source.weakReferencePower()
        );
    }

    @Nullable
    private static TapArea tapArea(List<TapPosition> taps) {
        List<double[]> corners = hull(taps);
        double area = 0, centerX = 0, centerY = 0;
        for (int i = 0, j = corners.size() - 1; i < corners.size(); j = i++) {
            double cross = corners.get(j)[0] * corners.get(i)[1] - corners.get(i)[0] * corners.get(j)[1];
            area += cross / 2;
            centerX += (corners.get(j)[0] + corners.get(i)[0]) * cross;
            centerY += (corners.get(j)[1] + corners.get(i)[1]) * cross;
        }

        if (corners.size() < 3 || Math.abs(area) < 1.0) {
            return null;
        }

        return new TapArea(corners, centerX / (6 * area), centerY / (6 * area), smallestCircle(corners));
    }

    // Not the hull of the taps: that leaves out what is between taps and walls.
    private static double[] smallestCircle(List<double[]> points) {
        double[] smallest = null;
        for (int i = 0; i < points.size(); i++) {
            for (int j = i + 1; j < points.size(); j++) {
                double[] a = points.get(i), b = points.get(j);
                smallest = smaller(smallest, new double[]{(a[0] + b[0]) / 2, (a[1] + b[1]) / 2,
                        Math.hypot(a[0] - b[0], a[1] - b[1]) / 2}, points);

                for (int k = j + 1; k < points.size(); k++) {
                    double[] c = points.get(k);
                    double d = 2 * (a[0] * (b[1] - c[1]) + b[0] * (c[1] - a[1]) + c[0] * (a[1] - b[1]));
                    if (Math.abs(d) < 1e-9) {
                        continue;
                    }

                    double aa = a[0] * a[0] + a[1] * a[1], bb = b[0] * b[0] + b[1] * b[1], cc = c[0] * c[0] + c[1] * c[1];
                    double x = (aa * (b[1] - c[1]) + bb * (c[1] - a[1]) + cc * (a[1] - b[1])) / d;
                    double y = (aa * (c[0] - b[0]) + bb * (a[0] - c[0]) + cc * (b[0] - a[0])) / d;
                    smallest = smaller(smallest, new double[]{x, y, Math.hypot(a[0] - x, a[1] - y)}, points);
                }
            }
        }

        return smallest;
    }

    @Nullable
    private static double[] smaller(@Nullable double[] smallest, double[] circle, List<double[]> points) {
        if (smallest != null && smallest[2] <= circle[2]) {
            return smallest;
        }

        for (double[] point : points) {
            if (Math.hypot(point[0] - circle[0], point[1] - circle[1]) > circle[2] + 1e-6) {
                return smallest;
            }
        }

        return circle;
    }

    @Nullable
    private static Direction direction(TapArea tapArea, Grid grid, double[] likelihood, Position estimate,
                                       List<Floor> floors, Map<UUID, Integer> floorIndex, List<TapPosition> taps,
                                       Map<UUID, double[]> totals, Source source) {
        double centerX = tapArea.centerX(), centerY = tapArea.centerY();

        double highest = 0;
        for (double value : likelihood) {
            highest = Math.max(highest, value);
        }

        double east = 0, north = 0, total = 0;
        for (int c = 0; c < likelihood.length; c++) {
            double dx = grid.x()[c] - centerX, dy = grid.y()[c] - centerY, distance = Math.hypot(dx, dy);
            if (distance > 0 && likelihood[c] >= DIRECTION_LIKELIHOOD_SHARE * highest) {
                east += likelihood[c] * dx / distance;
                north -= likelihood[c] * dy / distance;
                total += likelihood[c];
            }
        }

        double agreement = Math.hypot(east, north) / total;
        double deviation = agreement <= 0 ? 180 : Math.toDegrees(Math.sqrt(-2 * Math.log(Math.min(1, agreement))));
        if (deviation > MAXIMUM_DIRECTION_DEVIATION_DEGREES) {
            return null;
        }

        double degrees = Math.toDegrees(Math.atan2(estimate.x() - centerX, -(estimate.y() - centerY)));

        double[] strengths = taps.stream()
                .mapToDouble(tap -> totals.get(tap.uuid())[0] / totals.get(tap.uuid())[1])
                .toArray();

        return new Direction((degrees + 360.0) % 360.0, deviation, distance(floors, floorIndex, taps, strengths,
                floorIndex.get(estimate.floorId()), centerX, centerY, Math.toRadians(degrees), source,
                Math.hypot(estimate.x() - centerX, estimate.y() - centerY)));
    }

    private static Distance distance(List<Floor> floors, Map<UUID, Integer> floorIndex, List<TapPosition> taps,
                                     double[] strengths, int floor, double centerX, double centerY, double radians,
                                     Source source, double positionDistance) {
        double usual = source.usualReferencePower();
        double[] powers = {usual - USUAL_SENDER_DEVIATION_DB, usual, usual + USUAL_SENDER_DEVIATION_DB};
        double[] distances = new double[powers.length];
        int open = 0;
        for (double distance = MAXIMUM_DISTANCE_METERS; distance > 0 && open < powers.length; distance -= DISTANCE_STEP_METERS) {
            double x = centerX + Math.sin(radians) * distance, y = centerY - Math.cos(radians) * distance;
            double power = 0;
            for (int i = 0; i < strengths.length; i++) {
                TapPosition tap = taps.get(i);
                power += (strengths[i] + loss(floors, floorIndex.get(tap.floorId()), tap, floor, x, y)) / strengths.length;
            }

            // A sender needs less strength the nearer it is, so the strongest one is met first.
            while (open < powers.length && power <= powers[powers.length - 1 - open]) {
                distances[powers.length - 1 - open] = distance;
                open++;
            }
        }

        return new Distance(Math.max(positionDistance, distances[1]), Math.max(positionDistance, distances[0]),
                Math.max(positionDistance, distances[2]));
    }

    private static List<double[]> hull(List<TapPosition> taps) {
        List<double[]> points = taps.stream()
                .map(tap -> new double[]{tap.x(), tap.y()})
                .sorted(Comparator.<double[]>comparingDouble(point -> point[0]).thenComparingDouble(point -> point[1]))
                .toList();

        List<double[]> hull = Lists.newArrayList();
        for (int pass = 0; pass < 2; pass++) {
            int start = hull.size();
            for (int i = 0; i < points.size(); i++) {
                double[] point = points.get(pass == 0 ? i : points.size() - 1 - i);
                while (hull.size() >= start + 2 && turn(hull.get(hull.size() - 2), hull.get(hull.size() - 1), point) <= 0) {
                    hull.remove(hull.size() - 1);
                }

                hull.add(point);
            }

            hull.remove(hull.size() - 1);
        }

        return hull;
    }

    private static double turn(double[] a, double[] b, double[] c) {
        return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
    }

    /*
     * A floor above or below all taps that recorded the source is left out: a source there cannot be told from a
     * weaker one on the nearest floor with taps.
     */
    private static int[] candidateFloors(List<Floor> floors, Map<UUID, Integer> floorIndex, Map<UUID, TapPosition> placed,
                                         List<TapSummary> summaries, @Nullable UUID onlyFloor) {
        if (onlyFloor != null) {
            return new int[]{floorIndex.get(onlyFloor)};
        }

        int lowest = Integer.MAX_VALUE, highest = Integer.MIN_VALUE;
        for (TapSummary summary : summaries) {
            int floor = floorIndex.get(placed.get(summary.uuid()).floorId());
            lowest = Math.min(lowest, floor);
            highest = Math.max(highest, floor);
        }

        if (highest - lowest + 1 > MAXIMUM_CANDIDATE_FLOORS) {
            int strongest = floorIndex.get(placed.get(summaries.get(0).uuid()).floorId());
            lowest = Math.max(lowest, Math.min(strongest - MAXIMUM_CANDIDATE_FLOORS / 2,
                    highest - MAXIMUM_CANDIDATE_FLOORS + 1));
            highest = lowest + MAXIMUM_CANDIDATE_FLOORS - 1;
        }

        int[] candidates = new int[highest - lowest + 1];
        for (int i = 0; i < candidates.length; i++) {
            candidates[i] = lowest + i;
        }

        return candidates;
    }

    private static Grid grid(List<Floor> floors, int[] candidates, Iterable<TapPosition> taps,
                             Map<UUID, Integer> floorIndex) {
        double[] building = null;
        double[][] boxes = new double[candidates.length][];
        for (int f = 0; f < floors.size(); f++) {
            double[] box = box(floors.get(f), f, taps, floorIndex);
            if (box != null) {
                building = building == null ? box.clone() : new double[]{Math.min(building[0], box[0]),
                        Math.min(building[1], box[1]), Math.max(building[2], box[2]), Math.max(building[3], box[3])};
            }

            for (int i = 0; i < candidates.length; i++) {
                if (candidates[i] == f) {
                    boxes[i] = box;
                }
            }
        }

        double area = 0;
        for (int i = 0; i < boxes.length; i++) {
            double[] box = boxes[i] == null ? building : boxes[i];
            double margin = Math.min(30, Math.max(5, 0.25 * Math.max(box[2] - box[0], box[3] - box[1])));
            boxes[i] = new double[]{box[0] - margin, box[1] - margin, box[2] + margin, box[3] + margin};
            area += (boxes[i][2] - boxes[i][0]) * (boxes[i][3] - boxes[i][1]);
        }

        double cellSize = Math.max(MINIMUM_CELL_SIZE_METERS, Math.sqrt(area / MAXIMUM_CELLS));

        int cells = 0;
        int[][] counts = new int[boxes.length][];
        for (int i = 0; i < boxes.length; i++) {
            counts[i] = new int[]{Math.max(1, (int) Math.ceil((boxes[i][2] - boxes[i][0]) / cellSize)),
                    Math.max(1, (int) Math.ceil((boxes[i][3] - boxes[i][1]) / cellSize))};
            cells += counts[i][0] * counts[i][1];
        }

        double[] x = new double[cells], y = new double[cells];
        int[] floor = new int[cells];
        int c = 0;
        for (int i = 0; i < boxes.length; i++) {
            for (int column = 0; column < counts[i][0]; column++) {
                for (int row = 0; row < counts[i][1]; row++) {
                    x[c] = boxes[i][0] + (column + 0.5) * cellSize;
                    y[c] = boxes[i][1] + (row + 0.5) * cellSize;
                    floor[c] = i;
                    c++;
                }
            }
        }

        return new Grid(x, y, floor, cellSize, boxes);
    }

    @Nullable
    private static double[] box(Floor floor, int index, Iterable<TapPosition> taps, Map<UUID, Integer> floorIndex) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        if (floor.bounds() != null) {
            minX = floor.bounds().minX();
            minY = floor.bounds().minY();
            maxX = floor.bounds().maxX();
            maxY = floor.bounds().maxY();
        }

        for (TapPosition tap : taps) {
            if (floorIndex.get(tap.floorId()) == index) {
                minX = Math.min(minX, tap.x());
                minY = Math.min(minY, tap.y());
                maxX = Math.max(maxX, tap.x());
                maxY = Math.max(maxY, tap.y());
            }
        }

        return minX > maxX ? null : new double[]{minX, minY, maxX, maxY};
    }

    private static double distance(List<Floor> floors, int tapFloor, TapPosition tap, int floor, double x, double y) {
        double dx = x - tap.x(), dy = y - tap.y();
        double dz = (floors.get(floor).elevation() + SOURCE_HEIGHT_METERS)
                - (floors.get(tapFloor).elevation() + TAP_HEIGHT_METERS);

        return Math.max(MINIMUM_DISTANCE_METERS, Math.sqrt(dx * dx + dy * dy + dz * dz));
    }

    private static double loss(List<Floor> floors, int tapFloor, TapPosition tap, int floor, double x, double y) {
        return 10.0 * floors.get(floor).pathLossExponent() * Math.log10(distance(floors, tapFloor, tap, floor, x, y))
                + FLOOR_ATTENUATION_DB * Math.abs(floor - tapFloor);
    }

    private static double cost(double sum, double squares, int count, Source source, double measurementWeight) {
        double power = referencePower(sum, count, source);

        return measurementWeight * (squares - 2 * power * sum + count * power * power)
                + STRONGER_SENDER_COST_PER_DB * (power - source.weakestReferencePower());
    }

    private static double referencePower(double sum, int count, Source source) {
        return Math.min(source.strongestReferencePower(), Math.max(source.weakestReferencePower(), sum / count));
    }

    private static double accuracy(Grid grid, double[] likelihood, double total, double x, double y, int taps) {
        double share = Math.min(MAXIMUM_ACCURACY_LIKELIHOOD_SHARE,
                ACCURACY_LIKELIHOOD_SHARE + ACCURACY_LIKELIHOOD_SHARE_PER_TAP * taps);
        double[] rings = new double[512];
        for (int c = 0; c < likelihood.length; c++) {
            if (likelihood[c] > 0) {
                int ring = (int) (Math.hypot(grid.x()[c] - x, grid.y()[c] - y) / grid.cellSize());
                rings[Math.min(rings.length - 1, ring)] += likelihood[c];
            }
        }

        double within = 0;
        for (int ring = 0; ring < rings.length; ring++) {
            within += rings[ring];
            if (within >= share * total) {
                return (ring + 1) * grid.cellSize();
            }
        }

        return rings.length * grid.cellSize();
    }

    private static double[] refine(List<Floor> floors, Map<UUID, Integer> floorIndex, int floor, double[] box,
                                   double startX, double startY, double cellSize, TapPosition[] taps, double[] strength,
                                   Source source, double measurementWeight) {
        int[] tapFloors = new int[taps.length];
        for (int i = 0; i < taps.length; i++) {
            tapFloors[i] = floorIndex.get(taps[i].floorId());
        }

        double x = startX, y = startY;
        double[] current = costAt(floors, floor, x, y, taps, tapFloors, strength, source, measurementWeight);
        double step = cellSize / 2;
        int evaluations = 0;
        while (step >= REFINEMENT_PRECISION_METERS && evaluations < 400) {
            boolean moved = false;
            for (double[] direction : new double[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                double nx = Math.min(box[2], Math.max(box[0], x + direction[0] * step));
                double ny = Math.min(box[3], Math.max(box[1], y + direction[1] * step));
                double[] next = costAt(floors, floor, nx, ny, taps, tapFloors, strength, source, measurementWeight);
                evaluations++;
                if (next[0] < current[0] - 1e-9) {
                    x = nx;
                    y = ny;
                    current = next;
                    moved = true;
                }
            }

            if (!moved) {
                step /= 2;
            }
        }

        return new double[]{x, y, current[1]};
    }

    private static double[] costAt(List<Floor> floors, int floor, double x, double y, TapPosition[] taps, int[] tapFloors,
                                   double[] strength, Source source, double measurementWeight) {
        double sum = 0, squares = 0;
        for (int i = 0; i < taps.length; i++) {
            double level = strength[i] + loss(floors, tapFloors[i], taps[i], floor, x, y);
            sum += level;
            squares += level * level;
        }

        return new double[]{
                cost(sum, squares, taps.length, source, measurementWeight),
                referencePower(sum, taps.length, source)
        };
    }

    private static boolean tellAPosition(Collection<UUID> taps, Map<UUID, TapPosition> placed) {
        return distinctPositions(taps, placed) >= MINIMUM_TAPS_FOR_POSITION
                && tapArea(taps.stream().map(placed::get).toList()) != null;
    }

    private static int distinctPositions(Iterable<UUID> taps, Map<UUID, TapPosition> placed) {
        List<double[]> seen = Lists.newArrayList();
        for (UUID uuid : taps) {
            TapPosition tap = placed.get(uuid);
            if (seen.stream().noneMatch(p -> Math.hypot(p[0] - tap.x(), p[1] - tap.y()) < 0.5)) {
                seen.add(new double[]{tap.x(), tap.y()});
            }
        }

        return seen.size();
    }

    /*
     * The readings of a source that does not move are off in the same way in every bucket, so more buckets do not
     * make the position more accurate than a single one is.
     */
    @Nullable
    private static Position estimate(List<Floor> floors, Map<UUID, Integer> floorIndex, Map<DateTime, Position> positions) {
        if (positions.isEmpty()) {
            return null;
        }

        Map<UUID, Integer> perFloor = Maps.newHashMap();
        positions.values().forEach(position -> perFloor.merge(position.floorId(), 1, Integer::sum));
        UUID floorId = perFloor.entrySet().stream()
                .max(Comparator.<Map.Entry<UUID, Integer>>comparingInt(Map.Entry::getValue)
                        .thenComparing(entry -> -floorIndex.get(entry.getKey())))
                .orElseThrow()
                .getKey();

        List<Position> onFloor = positions.values().stream()
                .filter(position -> position.floorId().equals(floorId))
                .toList();

        double x = onFloor.stream().mapToDouble(Position::x).average().orElseThrow();
        double y = onFloor.stream().mapToDouble(Position::y).average().orElseThrow();
        for (int i = 0; i < 50; i++) {
            double weights = 0, sumX = 0, sumY = 0;
            for (Position position : onFloor) {
                double weight = 1.0 / Math.max(0.05, Math.hypot(position.x() - x, position.y() - y));
                weights += weight;
                sumX += weight * position.x();
                sumY += weight * position.y();
            }

            x = sumX / weights;
            y = sumY / weights;
        }

        double middleX = x, middleY = y;
        double[] distances = onFloor.stream().mapToDouble(p -> Math.hypot(p.x() - middleX, p.y() - middleY)).sorted().toArray();
        double[] accuracies = onFloor.stream().mapToDouble(Position::accuracy).sorted().toArray();
        double[] powers = onFloor.stream().mapToDouble(Position::referencePower).sorted().toArray();
        int[] taps = onFloor.stream().mapToInt(Position::taps).sorted().toArray();

        return new Position(
                floorId,
                x,
                y,
                Math.max(accuracies[accuracies.length / 2], distances[(int) Math.floor((distances.length - 1) * 0.68)]),
                insidePlan(floors.get(floorIndex.get(floorId)), x, y),
                powers[powers.length / 2],
                taps[taps.length / 2]
        );
    }

    private static boolean insidePlan(Floor floor, double x, double y) {
        if (floor.areas().isEmpty()) {
            FloorPlans.Bounds bounds = floor.bounds();
            return bounds == null
                    || (x >= bounds.minX() && x <= bounds.maxX() && y >= bounds.minY() && y <= bounds.maxY());
        }

        for (List<double[]> area : floor.areas()) {
            boolean inside = false;
            for (int i = 0, j = area.size() - 1; i < area.size(); j = i++) {
                double[] a = area.get(i), b = area.get(j);
                if ((a[1] > y) != (b[1] > y) && x < (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]) + a[0]) {
                    inside = !inside;
                }
            }

            if (inside) {
                return true;
            }
        }

        return false;
    }

}
