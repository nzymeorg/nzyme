package app.nzyme.core.rest;

import app.nzyme.core.util.MetricNames;
import com.codahale.metrics.Timer;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Semaphore;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.dot11.Dot11;
import org.joda.time.Duration;
import app.nzyme.core.shared.db.TapBasedSignalStrengthResult;
import app.nzyme.core.dot11.db.TapBasedSignalStrengthResultHistogramEntry;
import app.nzyme.core.dot11.trilateration.LocationSolver;
import app.nzyme.core.floorplans.FloorPlans;
import app.nzyme.core.floorplans.db.FloorShapeEntry;
import app.nzyme.core.floorplans.db.TenantLocationEntry;
import app.nzyme.core.floorplans.db.TenantLocationFloorEntry;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.responses.floorplans.*;
import app.nzyme.core.rest.responses.locations.BssidAccessPointResponse;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import jakarta.annotation.Nullable;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Response;
import org.joda.time.DateTime;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

public class TrilaterationLocator {

    public static final String DESCRIPTION = "Calculates where the source was in the building of a location "
            + "from the signal strength that the placed taps of the location recorded of it, for every time bucket "
            + "and as one position for the whole time range. All floors with a tap that recorded the source and "
            + "the floors between them are considered, so the response also tells the floor. A position needs "
            + "recordings of at least three taps at different spots at the same time. With fewer, the response has "
            + "no position. A source outside of the area between the taps is mostly calculated to be inside of "
            + "it. An access point for which this is likely is marked as a sender weaker than usual. What holds "
            + "for such a source is the direction, which the response has as well. Only taps the calling user can "
            + "access are used, and of these the 64 with the strongest signal. Up to seven floors are searched. "
            + "A time range of up to 24 hours is divided into buckets of five minutes, one of up to 60 days into "
            + "hours and a longer one into days. For access points, what counts as weaker than usual follows the "
            + "access points with BSSIDs that are placed in the building, from up to 128 of their BSSIDs. "
            + "Positions are in meters, in the "
            + "coordinates of the floor plans.";

    private final NzymeNode nzyme;

    public TrilaterationLocator(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public static final int MAXIMUM_TAPS = 64;

    public static final long SHORTEST_BUCKET_MS = Duration.standardMinutes(5).getMillis();

    public static final int MAXIMUM_CALIBRATION_BSSIDS = 128;
    private static final Duration CALIBRATION_WINDOW = Duration.standardHours(1);

    private static final int LOCATION_CANDIDATES = 10;
    private static final int WAIT_SECONDS = 10;

    private static final Semaphore CALCULATIONS = new Semaphore(Math.max(2, Runtime.getRuntime().availableProcessors() / 2));

    private record PlacedTap(UUID id, Tap tap, FloorPlans.TapPlacement placement) { }

    public Response locate(AuthenticatedUser authenticatedUser,
                           @Nullable UUID locationUuid,
                            @Nullable UUID floorUuid,
                            List<TapBasedSignalStrengthResult> strengths,
                            Function<List<UUID>, List<TapBasedSignalStrengthResultHistogramEntry>> histogram,
                            TimeRange timeRange,
                            LocationSolver.Source source,
                            String targetDescription,
                            @Nullable String bssid) {
        if (floorUuid != null && locationUuid == null) {
            return badRequest("A floor can only be passed together with its location.");
        }

        List<UUID> strongestFirst = strengths.stream()
                .sorted(Comparator.comparingDouble(TapBasedSignalStrengthResult::signalStrength).reversed())
                .map(TapBasedSignalStrengthResult::tapUuid)
                .distinct()
                .collect(Collectors.toList());

        Optional<TenantLocationEntry> location = locationUuid == null
                ? locationOfStrongestTap(authenticatedUser, strongestFirst, timeRange)
                : nzyme.getAuthenticationService().findTenantLocation(
                        locationUuid, authenticatedUser.getOrganizationId(), authenticatedUser.getTenantId());

        if (location.isEmpty()) {
            return locationUuid == null
                    ? badRequest("No tap that is placed on a floor recorded this signal source in the selected "
                            + "time range.")
                    : Response.status(Response.Status.NOT_FOUND).build();
        }

        List<TenantLocationFloorEntry> floorEntries = nzyme.getFloorPlans().findFloors(location.get().uuid());
        if (floorUuid != null && floorEntries.stream().noneMatch(floor -> floor.uuid().equals(floorUuid))) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        // To the solver, each place a moved tap was at is a tap of its own, with the readings from that time.
        Set<UUID> floorIds = floorEntries.stream().map(TenantLocationFloorEntry::uuid).collect(Collectors.toSet());
        Map<UUID, List<FloorPlans.TapPlacement>> history = nzyme.getFloorPlans()
                .findTapPlacements(floorIds, strongestFirst, timeRange.from()).stream()
                .collect(Collectors.groupingBy(FloorPlans.TapPlacement::tapUuid));

        Map<UUID, Tap> taps = Maps.newHashMap();
        Map<UUID, List<PlacedTap>> placements = Maps.newHashMap();
        Map<UUID, PlacedTap> placedTaps = Maps.newHashMap();
        int omittedTaps = 0;
        for (UUID tapUuid : strongestFirst) {
            if (!history.containsKey(tapUuid)) {
                continue;
            }

            if (taps.size() >= MAXIMUM_TAPS) {
                omittedTaps++;
                continue;
            }

            Optional<Tap> tap = nzyme.getTapManager().findTap(tapUuid);
            if (tap.isEmpty()) {
                continue;
            }

            taps.put(tapUuid, tap.get());
            for (FloorPlans.TapPlacement placement : history.get(tapUuid)) {
                PlacedTap placed = new PlacedTap(UUID.randomUUID(), tap.get(), placement);
                placements.computeIfAbsent(tapUuid, k -> Lists.newArrayList()).add(placed);
                placedTaps.put(placed.id(), placed);
            }
        }

        if (strengths.stream().noneMatch(strength -> taps.containsKey(strength.tapUuid()))) {
            return badRequest("No tap that is placed on a floor of this location recorded this signal source in "
                    + "the selected time range.");
        }

        // A reading is an average over its bucket. One from a bucket in which the tap was moved is from two places.
        long recordedBucketSize = Bucketing.getConfig(timeRange).bucketSizeMs();
        long bucketSize = Math.max(recordedBucketSize, SHORTEST_BUCKET_MS);
        List<LocationSolver.Reading> readings = Lists.newArrayList();
        for (TapBasedSignalStrengthResultHistogramEntry signal : histogram.apply(Lists.newArrayList(taps.keySet()))) {
            for (PlacedTap placed : placements.getOrDefault(signal.tapUuid(), List.of())) {
                DateTime replacedAt = placed.placement().replacedAt();
                if (!signal.bucket().isBefore(placed.placement().placedAt())
                        && (replacedAt == null || !signal.bucket().plus(recordedBucketSize).isAfter(replacedAt))) {
                    long millis = signal.bucket().getMillis();
                    readings.add(new LocationSolver.Reading(new DateTime(millis - Math.floorMod(millis, bucketSize)),
                            placed.id(), signal.signalStrength()));
                    break;
                }
            }
        }

        List<LocationSolver.Floor> floors = solverFloors(location.get(), floorEntries);
        Calibration calibration = source == LocationSolver.Source.ACCESS_POINT
                ? calibration(location.get(), floors, placedTaps.values(), timeRange) : null;
        LocationSolver.Source calibrated = calibration == null ? source : source.shiftedBy(calibration.offset());
        LocationSolver.Result result;
        try {
            if (!CALCULATIONS.tryAcquire(WAIT_SECONDS, TimeUnit.SECONDS)) {
                return busy();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return busy();
        }

        try (Timer.Context ignored = nzyme.getMetrics().timer(MetricNames.TRILATERATION_SOLVE_TIMER).time()) {
            result = new LocationSolver().solve(
                    floors,
                    placedTaps.values().stream()
                            .map(placed -> new LocationSolver.TapPosition(placed.id(), placed.placement().floorId(),
                                    placed.placement().x(), placed.placement().y()))
                            .collect(Collectors.toList()),
                    readings,
                    calibrated,
                    floorUuid
            );
        } finally {
            CALCULATIONS.release();
        }

        Map<DateTime, TrilaterationPositionResponse> positions = Maps.newTreeMap();
        result.positions().forEach((bucket, position) -> positions.put(bucket, positionResponse(position)));

        // The taps of the response are in the order of the result. A reading names its tap by its place in it.
        Map<UUID, Integer> tapIndex = Maps.newHashMap();
        for (LocationSolver.TapSummary summary : result.taps()) {
            tapIndex.put(summary.uuid(), tapIndex.size());
        }

        Map<DateTime, Map<Integer, double[]>> recorded = Maps.newTreeMap();
        for (LocationSolver.Reading reading : readings) {
            Integer index = tapIndex.get(reading.tapUuid());
            if (index != null) {
                double[] sum = recorded.computeIfAbsent(reading.bucket(), k -> Maps.newTreeMap())
                        .computeIfAbsent(index, k -> new double[2]);
                sum[0] += reading.signalStrength();
                sum[1]++;
            }
        }

        List<TrilaterationTimelineResponse.TrilaterationTimelineBucketResponse> timeline = Lists.newArrayList();
        recorded.forEach((bucket, bucketReadings) -> timeline.add(TrilaterationTimelineResponse.TrilaterationTimelineBucketResponse.create(
                bucket,
                bucketReadings.entrySet().stream()
                        .map(tap -> List.<Number>of(tap.getKey(), rounded(tap.getValue()[0] / tap.getValue()[1])))
                        .collect(Collectors.toList())
        )));

        FloorPlans.AccessPointOfBssid accessPoint = bssid == null ? null : nzyme.getFloorPlans()
                .findAccessPointsOfBssids(location.get().organizationId(), location.get().tenantId(), List.of(bssid))
                .get(bssid);
        LocationSolver.Position estimate = result.estimate();
        LocationSolver.Direction direction = result.direction();
        Float north = nzyme.getFloorPlans().findBuildingNorth(location.get().uuid());

        return Response.ok(TrilaterationResponse.builder()
                .locationId(location.get().uuid())
                .locationName(location.get().name())
                .floorId(result.likelyFloor())
                .position(estimate == null ? null : positionResponse(estimate))
                .positions(positions)
                .likelihood(result.likelihood().stream()
                        .map(floor -> TrilaterationFloorLikelihoodResponse.create(
                                floor.floorId(),
                                rounded(floor.cellSize()),
                                rounded(floor.share()),
                                floor.cells().stream()
                                        .map(cell -> new double[]{rounded(cell.x()), rounded(cell.y()), rounded(cell.likelihood())})
                                        .collect(Collectors.toList())
                        ))
                        .collect(Collectors.toList()))
                .taps(result.taps().stream()
                        .map(summary -> {
                            PlacedTap placed = placedTaps.get(summary.uuid());
                            return TrilaterationTapResponse.create(placed.tap().uuid(), placed.tap().name(),
                                    placed.placement().floorId(), placed.placement().x(), placed.placement().y(),
                                    placed.placement().replacedAt(), rounded(summary.signalStrength()),
                                    summary.buckets());
                        })
                        .collect(Collectors.toList()))
                .tapsRequired(LocationSolver.MINIMUM_TAPS_FOR_POSITION)
                .tapsLimit(MAXIMUM_TAPS)
                .tapsOmitted(omittedTaps)
                .buckets(result.buckets())
                .referenceSignalStrength(estimate == null ? null : rounded(estimate.referencePower()))
                .outsideOfPlanPercentage(rounded(result.outsideOfPlanPercentage()))
                .isOutsideOfPlan(result.outsideOfPlan())
                .direction(direction == null ? null
                        : rounded(((direction.degrees() - (north == null ? 0 : north)) % 360 + 360) % 360))
                .directionOnPlan(direction == null ? null : rounded(direction.degrees()))
                .directionDeviation(direction == null ? null : rounded(direction.deviation()))
                .directionDistance(direction == null ? null : rounded(direction.distance().usual()))
                .directionDistanceMinimum(direction == null ? null : rounded(direction.distance().nearest()))
                .directionDistanceMaximum(direction == null ? null : rounded(direction.distance().farthest()))
                .isPositionOutsideOfTaps(result.positionOutsideOfTaps())
                .isSenderWeakerThanUsual(result.senderWeakerThanUsual())
                .senderStrengthOffset(calibration == null ? null : rounded(calibration.offset()))
                .calibrationAccessPoints(calibration == null ? 0 : calibration.accessPoints())
                .timeline(TrilaterationTimelineResponse.create(
                        timeRange.isAllTime() ? null : timeRange.from(),
                        timeRange.isAllTime() ? null : timeRange.to(),
                        bucketSize,
                        timeline
                ))
                .accessPoint(accessPoint == null ? null : BssidAccessPointResponse.create(accessPoint))
                .accessPointDistance(accessPoint == null || estimate == null
                        || !accessPoint.floorId().equals(estimate.floorId())
                        ? null : rounded(Math.hypot(accessPoint.x() - estimate.x(), accessPoint.y() - estimate.y())))
                .generatedAt(DateTime.now())
                .targetDescription(targetDescription)
                .build()).build();
    }

    private Optional<TenantLocationEntry> locationOfStrongestTap(AuthenticatedUser authenticatedUser,
                                                                 List<UUID> strongestFirst,
                                                                 TimeRange timeRange) {
        for (UUID tapUuid : strongestFirst.subList(0, Math.min(LOCATION_CANDIDATES, strongestFirst.size()))) {
            Optional<UUID> locationId = nzyme.getFloorPlans().findLocationOfTapSince(tapUuid, timeRange.from());
            if (locationId.isEmpty()) {
                continue;
            }

            Optional<TenantLocationEntry> location = nzyme.getAuthenticationService().findTenantLocation(
                    locationId.get(), authenticatedUser.getOrganizationId(), authenticatedUser.getTenantId());
            if (location.isPresent()) {
                return location;
            }
        }

        return Optional.empty();
    }

    private record Calibration(double offset, int accessPoints) { }

    @Nullable
    private Calibration calibration(TenantLocationEntry location,
                                    List<LocationSolver.Floor> floors,
                                    Collection<PlacedTap> placedTaps,
                                    TimeRange timeRange) {
        List<FloorPlans.PlacedAccessPoint> accessPoints = nzyme.getFloorPlans()
                .findPlacedAccessPointsWithBssids(location.uuid());
        if (accessPoints.isEmpty()) {
            return null;
        }

        DateTime to = timeRange.isAllTime() ? DateTime.now() : timeRange.to();
        DateTime from = to.minus(CALIBRATION_WINDOW);
        Map<UUID, LocationSolver.TapPosition> taps = standingTaps(
                placedTaps.stream().map(PlacedTap::placement).collect(Collectors.toList()), from, to);

        Map<UUID, Map<UUID, double[]>> recorded = Maps.newHashMap();
        for (RecordedBssid bssid : recordedBssids(accessPoints, taps, from, to)) {
            bssid.signalStrengths().forEach((tap, signalStrength) -> {
                double[] sum = recorded.computeIfAbsent(bssid.accessPoint().id(), k -> Maps.newHashMap())
                        .computeIfAbsent(tap, k -> new double[2]);
                sum[0] += signalStrength;
                sum[1]++;
            });
        }

        List<LocationSolver.KnownSource> known = Lists.newArrayList();
        for (FloorPlans.PlacedAccessPoint accessPoint : accessPoints) {
            Map<UUID, double[]> sums = recorded.get(accessPoint.id());
            if (sums != null) {
                known.add(new LocationSolver.KnownSource(accessPoint.floorId(), accessPoint.x(), accessPoint.y(),
                        sums.entrySet().stream().collect(Collectors.toMap(
                                Map.Entry::getKey, sum -> sum.getValue()[0] / sum.getValue()[1]))));
            }
        }

        if (known.isEmpty()) {
            return null;
        }

        return new Calibration(LocationSolver.accessPointStrengthOffset(floors, taps.values(), known), known.size());
    }

    public LocationSolver.ExponentEstimate estimatePathLossExponent(TenantLocationEntry location,
                                                                             UUID floorId,
                                                                             List<UUID> tapUuids) {
        List<FloorPlans.PlacedAccessPoint> accessPoints = nzyme.getFloorPlans()
                .findPlacedAccessPointsWithBssids(location.uuid()).stream()
                .filter(accessPoint -> accessPoint.floorId().equals(floorId))
                .collect(Collectors.toList());
        if (accessPoints.isEmpty()) {
            return LocationSolver.ExponentEstimate.none(LocationSolver.ExponentFinding.NO_SOURCES, 0);
        }

        if (tapUuids.isEmpty()) {
            return LocationSolver.ExponentEstimate.none(LocationSolver.ExponentFinding.TOO_FEW_PAIRS, 0);
        }

        List<TenantLocationFloorEntry> floorEntries = nzyme.getFloorPlans().findFloors(location.uuid());
        DateTime to = DateTime.now(), from = to.minus(CALIBRATION_WINDOW);
        Map<UUID, LocationSolver.TapPosition> taps = standingTaps(nzyme.getFloorPlans().findTapPlacements(
                floorEntries.stream().map(TenantLocationFloorEntry::uuid).collect(Collectors.toSet()), tapUuids, from),
                from, to);

        List<LocationSolver.KnownSource> known = recordedBssids(accessPoints, taps, from, to).stream()
                .map(bssid -> new LocationSolver.KnownSource(bssid.accessPoint().floorId(), bssid.accessPoint().x(),
                        bssid.accessPoint().y(), bssid.signalStrengths()))
                .collect(Collectors.toList());

        // The access points are there. Without recordings of them, it is recordings that are missing.
        LocationSolver.ExponentEstimate estimate = LocationSolver.pathLossExponent(
                solverFloors(floorEntries, Map.of()), floorId, taps.values(), known);

        return estimate.finding() == LocationSolver.ExponentFinding.NO_SOURCES
                ? LocationSolver.ExponentEstimate.none(LocationSolver.ExponentFinding.TOO_FEW_PAIRS, 0) : estimate;
    }

    private static Map<UUID, LocationSolver.TapPosition> standingTaps(Collection<FloorPlans.TapPlacement> placements,
                                                                     DateTime from,
                                                                     DateTime to) {
        Map<UUID, LocationSolver.TapPosition> taps = Maps.newHashMap();
        for (FloorPlans.TapPlacement placement : placements) {
            if (!placement.placedAt().isAfter(from)
                    && (placement.replacedAt() == null || !placement.replacedAt().isBefore(to))) {
                taps.put(placement.tapUuid(), new LocationSolver.TapPosition(placement.tapUuid(), placement.floorId(),
                        placement.x(), placement.y()));
            }
        }

        return taps;
    }

    private record RecordedBssid(FloorPlans.PlacedAccessPoint accessPoint, Map<UUID, Double> signalStrengths) { }

    private List<RecordedBssid> recordedBssids(List<FloorPlans.PlacedAccessPoint> accessPoints,
                                               Map<UUID, LocationSolver.TapPosition> taps,
                                               DateTime from,
                                               DateTime to) {
        if (taps.isEmpty()) {
            return List.of();
        }

        Map<String, FloorPlans.PlacedAccessPoint> byBssid = Maps.newLinkedHashMap();
        for (int turn = 0; byBssid.size() < MAXIMUM_CALIBRATION_BSSIDS; turn++) {
            boolean any = false;
            for (FloorPlans.PlacedAccessPoint accessPoint : accessPoints) {
                if (turn < accessPoint.bssids().size() && byBssid.size() < MAXIMUM_CALIBRATION_BSSIDS) {
                    byBssid.put(accessPoint.bssids().get(turn), accessPoint);
                    any = true;
                }
            }

            if (!any) {
                break;
            }
        }

        Map<String, Map<UUID, Double>> recorded = Maps.newLinkedHashMap();
        for (Dot11.BssidTapSignalStrength strength : nzyme.getDot11().findSignalStrengthOfBssidsPerTap(
                byBssid.keySet(), TimeRange.create(from, to, false), Lists.newArrayList(taps.keySet()))) {
            recorded.computeIfAbsent(strength.bssid(), k -> Maps.newHashMap())
                    .put(strength.tapUuid(), strength.signalStrength());
        }

        return recorded.entrySet().stream()
                .map(bssid -> new RecordedBssid(byBssid.get(bssid.getKey()), bssid.getValue()))
                .collect(Collectors.toList());
    }

    private List<LocationSolver.Floor> solverFloors(TenantLocationEntry location, List<TenantLocationFloorEntry> floorEntries) {
        Map<UUID, List<FloorShapeEntry>> shapes = Maps.newHashMap();
        for (FloorShapeEntry shape : nzyme.getFloorPlans().findPlanShapesOfLocation(location.uuid())) {
            shapes.computeIfAbsent(shape.floorId(), k -> Lists.newArrayList()).add(shape);
        }

        return solverFloors(floorEntries, shapes);
    }

    private static List<LocationSolver.Floor> solverFloors(List<TenantLocationFloorEntry> floorEntries,
                                                           Map<UUID, List<FloorShapeEntry>> shapes) {
        List<LocationSolver.Floor> floors = Lists.newArrayList();
        double elevation = 0;
        for (TenantLocationFloorEntry floor : floorEntries) {
            double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
            List<List<double[]>> areas = Lists.newArrayList();
            for (FloorShapeEntry shape : shapes.getOrDefault(floor.layoutSourceId(), List.of())) {
                for (double[] point : shape.points()) {
                    minX = Math.min(minX, point[0]);
                    minY = Math.min(minY, point[1]);
                    maxX = Math.max(maxX, point[0]);
                    maxY = Math.max(maxY, point[1]);
                }

                if (shape.closed() && shape.points().size() >= 3) {
                    areas.add(shape.points());
                }
            }

            floors.add(new LocationSolver.Floor(
                    floor.uuid(),
                    elevation,
                    floor.pathLossExponent(),
                    minX > maxX ? null : new FloorPlans.Bounds(minX, minY, maxX, maxY),
                    areas
            ));
            elevation += floor.ceilingHeight();
        }

        return floors;
    }

    private static TrilaterationPositionResponse positionResponse(LocationSolver.Position position) {
        return TrilaterationPositionResponse.create(position.floorId(), rounded(position.x()), rounded(position.y()),
                rounded(position.accuracy()), position.insidePlan(), position.taps());
    }

    private static double rounded(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static Response busy() {
        return Response.status(Response.Status.SERVICE_UNAVAILABLE)
                .entity(ErrorResponse.create("Too many positions are being calculated at the moment. Try again shortly."))
                .build();
    }

    private static Response badRequest(String message) {
        return Response.status(Response.Status.BAD_REQUEST).entity(ErrorResponse.create(message)).build();
    }

}
