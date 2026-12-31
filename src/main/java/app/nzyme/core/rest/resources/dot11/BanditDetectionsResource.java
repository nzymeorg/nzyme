package app.nzyme.core.rest.resources.dot11;

import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.TooMuchDataException;
import app.nzyme.core.dot11.bandits.BanditDefinition;
import app.nzyme.core.dot11.bandits.BanditDetections;
import app.nzyme.core.dot11.bandits.BanditExclusions;
import app.nzyme.core.dot11.bandits.BanditMatchType;
import app.nzyme.core.dot11.bandits.BanditMatcher;
import app.nzyme.core.dot11.bandits.BanditObservable;
import app.nzyme.core.dot11.bandits.BanditSenders;
import app.nzyme.core.dot11.trilateration.LocationSolver;
import app.nzyme.core.rest.TrilaterationLocator;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.requests.UUIDListRequest;
import app.nzyme.core.rest.responses.dot11.bandits.BanditDetectionBanditCountResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditDetectionDetailsResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditDetectionHistogramValueResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditDetectionLimitResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditDetectionListResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditDetectionExclusionResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditDetectionResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditDetectionsDeletedResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditSameSenderDetectionResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditSenderResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditEvidenceResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditSightingResponse;
import app.nzyme.core.rest.responses.floorplans.TrilaterationResponse;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.plugin.rest.security.PermissionLevel;
import app.nzyme.plugin.rest.security.RESTSecured;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import io.swagger.v3.oas.annotations.ExternalDocumentation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Nullable;
import jakarta.validation.Valid;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.joda.time.DateTime;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Path("/api/dot11/bandits/detections")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Detected Bandits", description = "A detected bandit is a BSSID that matched a rule of a bandit "
        + "definition. Reports of taps are compared with the bandits from Nzyme Connect and the custom bandits of "
        + "the tenant as they arrive. There is one detection per bandit and BSSID. A bandit that names itself in "
        + "what it sends, like a Pwnagotchi with its identity, has one detection per BSSID and device ID, "
        + "because several such devices can send from the same BSSID. A detection is recorded per tap, shown "
        + "for the taps you select, and holds what each tap observed: the rule that matched and the values it "
        + "matched on, up to 32 SSIDs and 32 fingerprints of the BSSID, and the signal strength. A report records "
        + "at most 500 detections, and a tap holds at most 1,000 detections of one bandit: with that many, a "
        + "new BSSID or device of the bandit takes the place of the detection that was not seen for the longest "
        + "time, and is not recorded while every detection was seen within the last hour. The alert of a "
        + "detection is raised again at most once a minute. "
        + "Detections are retention cleaned with the other WiFi data and stay when the "
        + "definition of their bandit changes or goes away. Bandit exclusions leave out what is known and "
        + "expected.",
        externalDocs = @ExternalDocumentation(description = "WiFi bandits in the Nzyme documentation",
                url = "https://go.nzyme.org/wifi-bandits"))
public class BanditDetectionsResource extends Dot11BssidScopedResource {

    private static final String MANAGE_PERMISSION = "dot11_monitoring_manage";

    private static final int MAX_PAGE_SIZE = 250;
    private static final int MAX_BANDIT_COUNTS = 25;

    private static final String FILTERS_DESCRIPTION = "JSON encoded filter definition as produced by the web interface filter builder. Fields: bandit_name, bandit_source, bandit_id, bssid, device_id, device_name, ssid, fingerprint.";
    private static final String TAPS_DESCRIPTION = "Comma separated list of tap UUIDs to include, or * for all taps the user can access. Without it, the result is empty.";
    private static final String TIME_RANGE_DESCRIPTION = "Time range selector. Accepts the same format as the web interface time range picker.";

    @GET
    @Operation(operationId = "findDetectedBandits", summary = "List detected bandits",
            description = "Returns the detections that the selected taps recorded at any point inside the time "
                    + "range, with the 25 bandits that were detected at the most BSSIDs. Sorts by the time a "
                    + "detection was last seen, descending, unless you pass a sorting column and direction. A "
                    + "detection has the SSIDs, the rule, the strongest signal of the selected taps and the "
                    + "number of senders they recorded at its BSSID in the 15 minutes before it was last seen. "
                    + "The response also names the selected taps that hold the limit of detections of a bandit.")
    @ApiResponse(responseCode = "200", description = "Detections found.",
            content = @Content(schema = @Schema(implementation = BanditDetectionListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown sorting column or direction, page size above 250, or a negative page size or offset.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response findAll(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = TIME_RANGE_DESCRIPTION) @QueryParam("time_range") @Valid String timeRangeParameter,
                            @Parameter(description = FILTERS_DESCRIPTION) @QueryParam("filters") String filtersParameter,
                            @Parameter(description = TAPS_DESCRIPTION) @QueryParam("taps") String taps,
                            @Parameter(description = "Sorting column: BANDIT_NAME, BSSID, DEVICE_NAME, TAP_COUNT, SIGNAL_STRENGTH, FIRST_SEEN or LAST_SEEN. Omit to sort by LAST_SEEN.") @QueryParam("order_column") @Nullable String orderColumnParam,
                            @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                            @Parameter(description = "Page size. Cannot exceed 250.") @QueryParam("limit") int limit,
                            @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<UUID> tapUuids = tapsOfTenant(getAuthenticatedUser(sc), taps, organizationId, tenantId);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        if (limit > MAX_PAGE_SIZE || limit < 0 || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        BanditDetections.OrderColumn orderColumn = BanditDetections.OrderColumn.LAST_SEEN;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = BanditDetections.OrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        BanditDetections detections = nzyme.getDot11().bandits().detections();

        List<BanditDetections.BanditCount> counts = detections.countByBandit(
                timeRange, filters, tapUuids, MAX_BANDIT_COUNTS + 1);
        boolean moreBandits = counts.size() > MAX_BANDIT_COUNTS;

        List<BanditDetectionBanditCountResponse> bandits = Lists.newArrayList();
        for (BanditDetections.BanditCount count : moreBandits ? counts.subList(0, MAX_BANDIT_COUNTS) : counts) {
            bandits.add(BanditDetectionBanditCountResponse.create(
                    count.banditSource().name(),
                    count.banditSource().title(),
                    count.banditId(),
                    count.banditName(),
                    count.detections()
            ));
        }

        List<BanditDetections.Detection> page = detections.findAll(
                timeRange, filters, tapUuids, orderColumn, orderDirection, limit, offset);

        Map<String, DateTime> lastSeenOfBssids = Maps.newHashMap();
        for (BanditDetections.Detection detection : page) {
            if (detection.deviceId() == null) {
                lastSeenOfBssids.merge(detection.bssid(), detection.lastSeen(),
                        (known, seen) -> seen.isAfter(known) ? seen : known);
            }
        }

        Map<String, Integer> senderCounts;
        try {
            senderCounts = detections.countSendersLastSeen(lastSeenOfBssids, tapUuids);
        } catch (TooMuchDataException e) {
            senderCounts = null;
        }

        Map<UUID, List<BanditExclusions.Exclusion>> excludedBy = nzyme.getDot11().bandits()
                .excludedBy(page, accessibleTaps(sc, organizationId, tenantId), organizationId, tenantId);

        List<BanditDetectionResponse> result = Lists.newArrayList();
        for (BanditDetections.Detection detection : page) {
            result.add(toResponse(detection, tapUuids, organizationId, tenantId,
                    excludedBy.getOrDefault(detection.uuid(), List.of()),
                    detection.deviceId() == null && senderCounts != null
                            ? senderCounts.get(detection.bssid()) : null));
        }

        Map<UUID, String> tapNames = Maps.newHashMap();
        List<BanditDetectionLimitResponse> limits = Lists.newArrayList();
        for (BanditDetections.LimitReached reached : detections.findLimitsReached(tapUuids)) {
            limits.add(BanditDetectionLimitResponse.create(
                    reached.tapUuid(),
                    tapNames.computeIfAbsent(reached.tapUuid(), tap ->
                            nzyme.getTapManager().findTap(tap).map(Tap::name).orElse(null)),
                    reached.banditSource().name(),
                    reached.banditId(),
                    reached.banditName(),
                    BanditDetections.MAX_DETECTIONS_PER_BANDIT_AND_TAP
            ));
        }

        return Response.ok(BanditDetectionListResponse.create(
                detections.count(timeRange, filters, tapUuids), bandits, moreBandits, result, limits
        )).build();
    }

    @GET
    @Path("/histogram")
    @Operation(operationId = "findDetectedBanditsHistogram", summary = "Get detected bandits histogram",
            description = "Returns an object keyed by bucket timestamp with the number of detections the selected "
                    + "taps first recorded in each bucket. The bucket size is chosen automatically from the time "
                    + "range.")
    @ApiResponse(responseCode = "200", description = "Histogram found. The response is an object keyed by bucket timestamp.",
            content = @Content(schema = @Schema(implementation = Object.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response histogram(@Parameter(hidden = true) @Context SecurityContext sc,
                              @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                              @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                              @Parameter(description = TIME_RANGE_DESCRIPTION) @QueryParam("time_range") @Valid String timeRangeParameter,
                              @Parameter(description = FILTERS_DESCRIPTION) @QueryParam("filters") String filtersParameter,
                              @Parameter(description = TAPS_DESCRIPTION) @QueryParam("taps") String taps) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<UUID> tapUuids = tapsOfTenant(getAuthenticatedUser(sc), taps, organizationId, tenantId);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        Map<DateTime, BanditDetectionHistogramValueResponse> response = Maps.newTreeMap();
        for (BanditDetections.HistogramBucket bucket : nzyme.getDot11().bandits().detections().histogram(
                timeRange, Bucketing.getConfig(timeRange), filters, tapUuids)) {
            response.put(bucket.bucket(),
                    BanditDetectionHistogramValueResponse.create(bucket.bucket(), bucket.detections()));
        }

        return Response.ok(response).build();
    }

    @GET
    @Path("/show/{uuid}")
    @Operation(operationId = "findDetectedBandit", summary = "Get a detected bandit",
            description = "Returns one detection with what each tap observed, the tap that saw it last first. It "
                    + "is only found if a tap of the passed tenant that the calling user can access recorded it, "
                    + "and has the observations of those taps only. The definition of the bandit is part of the "
                    + "response if it still exists.")
    @ApiResponse(responseCode = "200", description = "Detection found.",
            content = @Content(schema = @Schema(implementation = BanditDetectionDetailsResponse.class)))
    @ApiResponse(responseCode = "404", description = "Detection, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response findOne(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "Detection UUID.") @PathParam("uuid") UUID uuid) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<UUID> tapUuids = accessibleTaps(sc, organizationId, tenantId);
        BanditDetections detections = nzyme.getDot11().bandits().detections();

        Optional<BanditDetections.Detection> detection = detections.findOne(uuid, tapUuids);
        if (detection.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Map<UUID, String> tapNames = Maps.newHashMap();
        List<BanditSightingResponse> sightings = Lists.newArrayList();
        for (BanditDetections.Sighting sighting : detections.findSightings(uuid, tapUuids)) {
            sightings.add(BanditSightingResponse.create(
                    sighting.tapUuid(),
                    tapNames.computeIfAbsent(sighting.tapUuid(), tap ->
                            nzyme.getTapManager().findTap(tap).map(Tap::name).orElse(null)),
                    sighting.ruleId(),
                    sighting.evidence().stream().map(BanditDetectionsResource::evidence).toList(),
                    sighting.ssids(),
                    sighting.fingerprints(),
                    sighting.details(),
                    sighting.signalStrength(),
                    sighting.firstSeen(),
                    sighting.lastSeen()
            ));
        }

        Optional<BanditDefinition> bandit = nzyme.getDot11().bandits().findDefinition(
                detection.get().banditSource(), detection.get().banditId(), organizationId, tenantId);

        boolean manages = userHasPermission(getAuthenticatedUser(sc), MANAGE_PERMISSION);

        BanditDetections.Senders senders = senders(detection.get(), tapUuids);
        BanditDetections.SameSenders sameSenders = sameSenders(detection.get(), senders, tapUuids);
        Map<BanditSenders.Id, String> senderNames = senders == null ? Map.of() : nzyme.getDot11().bandits()
                .senderNames()
                .find(organizationId, tenantId, senders.senders().stream().map(BanditSenders.Sender::id).toList());

        return Response.ok(BanditDetectionDetailsResponse.create(
                toResponse(detection.get(), tapUuids, organizationId, tenantId,
                        nzyme.getDot11().bandits()
                                .excludedBy(List.of(detection.get()), tapUuids, organizationId, tenantId)
                                .getOrDefault(uuid, List.of()),
                        null),
                bandit.map(b -> BanditsResource.definitionResponse(
                        manages ? b : new BanditDefinition(b.source(), b.id(), b.name(), b.description(),
                                b.category(), b.bandit(), b.level(), List.of()), 0, null, null,
                        getAuthenticatedUser(sc).isSuperAdministrator(),
                        nzyme.getDot11().bandits().enabled(b.source(), b.id(), organizationId, tenantId),
                        null)).orElse(null),
                sightings,
                senders == null ? null : senders.senders().stream()
                        .map(sender -> BanditSenderResponse.create(
                                sender.id().toString(),
                                senderNames.get(sender.id()),
                                sender.id().clock().name(),
                                sender.id().startedAt(),
                                sender.id().fixedTimestamp(),
                                sender.firstSeen(),
                                sender.lastSeen(), sender.tapCount(), sender.signalStrength(),
                                sender.seenWithOthers(),
                                sameSenders == null
                                        ? null : sameSenders.otherBssids().getOrDefault(sender.id(), 0)))
                        .toList(),
                senders != null && senders.more(),
                sameSenders == null ? null : sameSenders.detections().stream()
                        .map(same -> BanditSameSenderDetectionResponse.create(same.sender().toString(),
                                same.detectionUuid(), same.banditName(), same.bssid(), same.lastSeen()))
                        .toList(),
                sameSenders != null && sameSenders.more()
        )).build();
    }

    @GET
    @Path("/show/{uuid}/location")
    @Operation(operationId = "findDetectedBanditLocation", summary = "Locate a detected bandit in a building",
            description = TrilaterationLocator.DESCRIPTION + " The signal is that of the BSSID of the detection. "
                    + "A detection of a bandit that names itself, like a Pwnagotchi, is located from the signal "
                    + "the taps measured of that one device, because other devices can send from the same BSSID. "
                    + "That signal is kept in buckets of five minutes, for up to "
                    + BanditDetections.MAX_DEVICE_SIGNALS_PER_TAP_AND_BUCKET + " devices per tap and bucket. The "
                    + "devices with the strongest signal are taken first. Where several devices sent from the "
                    + "BSSID of another detection, one of them is located by passing its ID, as listed "
                    + "with the detection, as sender. The signal of senders is kept in the same way, for up to "
                    + BanditDetections.MAX_SENDER_SIGNALS_PER_TAP_AND_BUCKET + " senders per tap and bucket.")
    @ApiResponse(responseCode = "200", description = "Location calculated.",
            content = @Content(schema = @Schema(implementation = TrilaterationResponse.class)))
    @ApiResponse(responseCode = "400", description = "No placed tap that the calling user can access recorded the "
            + "detected bandit in the time range, or a floor was passed without its location.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "Detection, organization, tenant, location or floor not found, or not accessible by the calling user.", content = @Content)
    public Response location(@Parameter(hidden = true) @Context SecurityContext sc,
                             @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                             @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                             @Parameter(description = "Detection UUID.") @PathParam("uuid") UUID uuid,
                             @Parameter(description = "Floor UUID, to only consider positions on this floor. Needs the location.") @QueryParam("floor_uuid") @Nullable UUID floorUuid,
                             @Parameter(description = "Location UUID. Omit to let Nzyme pick the location of the tap that recorded the strongest signal.") @QueryParam("location_uuid") @Nullable UUID locationUuid,
                             @Parameter(description = "ID of a sender of the detection, to locate only this sender. Not for detections of a device that names itself.") @QueryParam("sender") @Nullable String senderParameter,
                             @Parameter(description = TIME_RANGE_DESCRIPTION) @QueryParam("time_range") @Valid String timeRangeParameter) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<UUID> tapUuids = accessibleTaps(sc, organizationId, tenantId);
        BanditDetections detections = nzyme.getDot11().bandits().detections();

        Optional<BanditDetections.Detection> detection = detections.findOne(uuid, tapUuids);
        if (detection.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        String bssid = detection.get().bssid();
        String deviceId = detection.get().deviceId();

        if (senderParameter != null && !senderParameter.isBlank()) {
            Optional<BanditSenders.Id> id = BanditSenders.Id.parse(senderParameter);
            if (id.isEmpty()) {
                return Response.status(Response.Status.BAD_REQUEST)
                        .entity(ErrorResponse.create("The sender is not a valid sender ID."))
                        .build();
            }

            if (deviceId != null) {
                return Response.status(Response.Status.BAD_REQUEST)
                        .entity(ErrorResponse.create("A detection of a device that names itself has no senders."))
                        .build();
            }

            // The ID of a sender moves with the clock of its device, also between two requests.
            Optional<BanditSenders.Sender> sender = detections
                    .findSenders(bssid, detection.get().lastSeen(), tapUuids).senders().stream()
                    .filter(s -> s.id().clock() == id.get().clock()
                            && Math.abs(s.id().value() - id.get().value()) <= BanditSenders.TOLERANCE_SECONDS * 1000L)
                    .min(Comparator.comparingLong(s -> Math.abs(s.id().value() - id.get().value())));
            if (sender.isEmpty()) {
                return Response.status(Response.Status.NOT_FOUND).build();
            }

            return new TrilaterationLocator(nzyme).locate(
                    getAuthenticatedUser(sc),
                    locationUuid,
                    floorUuid,
                    detections.findSenderSignalStrengthPerTap(bssid, sender.get(), timeRange, tapUuids),
                    taps -> detections.findSenderSignalStrengthPerTapHistogram(
                            bssid, sender.get(), timeRange, Bucketing.getConfig(timeRange), taps),
                    timeRange,
                    LocationSolver.Source.ACCESS_POINT,
                    "Sender of BSSID " + bssid,
                    bssid
            );
        }

        if (deviceId == null) {
            return new TrilaterationLocator(nzyme).locate(
                    getAuthenticatedUser(sc),
                    locationUuid,
                    floorUuid,
                    nzyme.getDot11().findBSSIDSignalStrengthPerTap(bssid, timeRange, tapUuids),
                    taps -> nzyme.getDot11()
                            .getBSSIDSignalStrengthPerTapHistogram(bssid, timeRange, Bucketing.getConfig(timeRange), taps),
                    timeRange,
                    LocationSolver.Source.ACCESS_POINT,
                    "BSSID " + bssid,
                    bssid
            );
        }

        return new TrilaterationLocator(nzyme).locate(
                getAuthenticatedUser(sc),
                locationUuid,
                floorUuid,
                detections.findDeviceSignalStrengthPerTap(bssid, deviceId, timeRange, tapUuids),
                taps -> detections.findDeviceSignalStrengthPerTapHistogram(
                        bssid, deviceId, timeRange, Bucketing.getConfig(timeRange), taps),
                timeRange,
                LocationSolver.Source.CLIENT,
                "Device " + (detection.get().deviceName() == null ? deviceId : detection.get().deviceName()),
                null
        );
    }

    @Nullable
    private BanditDetections.Senders senders(BanditDetections.Detection detection, List<UUID> tapUuids) {
        if (detection.deviceId() != null) {
            return new BanditDetections.Senders(List.of(), false);
        }

        try {
            return nzyme.getDot11().bandits().detections()
                    .findSenders(detection.bssid(), detection.lastSeen(), tapUuids);
        } catch (TooMuchDataException e) {
            return null;
        }
    }

    @Nullable
    private BanditDetections.SameSenders sameSenders(BanditDetections.Detection detection,
                                                     @Nullable BanditDetections.Senders senders,
                                                     List<UUID> tapUuids) {
        if (senders == null) {
            return null;
        }

        try {
            return nzyme.getDot11().bandits().detections()
                    .findSameSenders(detection.bssid(), detection.lastSeen(), senders.senders(), tapUuids);
        } catch (TooMuchDataException e) {
            return null;
        }
    }

    @DELETE
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{uuid}")
    @Operation(operationId = "deleteDetectedBandit", summary = "Delete a detected bandit",
            description = "Deletes what the taps of the tenant that the calling user can access recorded of a "
                    + "detection. The bandit is detected again if it is still in range. Requires the "
                    + "dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Detection deleted.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Detection, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response delete(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                           @Parameter(description = "Detection UUID.") @PathParam("uuid") UUID uuid) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (nzyme.getDot11().bandits().detections()
                .delete(List.of(uuid), accessibleTaps(sc, organizationId, tenantId)) == 0) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok().build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/many/delete")
    @Operation(operationId = "deleteDetectedBandits", summary = "Delete several detected bandits",
            description = "Deletes what the taps of the tenant that the calling user can access recorded of up to "
                    + "250 detections. Requires the dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Detections deleted. The response has the number of deleted detections.",
            content = @Content(schema = @Schema(implementation = BanditDetectionsDeletedResponse.class)))
    @ApiResponse(responseCode = "400", description = "Missing request body or more than 250 UUIDs.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response deleteMany(@Parameter(hidden = true) @Context SecurityContext sc,
                               @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                               @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                               @RequestBody(description = "The UUIDs of the detections to delete.", required = true, content = @Content(mediaType = "application/json")) UUIDListRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null || req.uuids() == null || req.uuids().size() > MAX_PAGE_SIZE || req.uuids().stream().anyMatch(Objects::isNull)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        int deleted = nzyme.getDot11().bandits().detections()
                .delete(req.uuids(), accessibleTaps(sc, organizationId, tenantId));

        return Response.ok(BanditDetectionsDeletedResponse.create(deleted)).build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/filtered/delete")
    @Operation(operationId = "deleteFilteredDetectedBandits", summary = "Delete all detected bandits that match a filter",
            description = "Deletes what the selected taps recorded of every detection that the list endpoint "
                    + "returns for the same time range, filters and taps. Requires the dot11_monitoring_manage "
                    + "feature permission.")
    @ApiResponse(responseCode = "200", description = "Detections deleted. The response has the number of deleted detections.",
            content = @Content(schema = @Schema(implementation = BanditDetectionsDeletedResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response deleteFiltered(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                   @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                   @Parameter(description = TIME_RANGE_DESCRIPTION) @QueryParam("time_range") @Valid String timeRangeParameter,
                                   @Parameter(description = FILTERS_DESCRIPTION) @QueryParam("filters") String filtersParameter,
                                   @Parameter(description = TAPS_DESCRIPTION) @QueryParam("taps") String taps) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        int deleted = nzyme.getDot11().bandits().detections().delete(
                parseTimeRangeQueryParameter(timeRangeParameter),
                parseFilters(filtersParameter, sc),
                tapsOfTenant(getAuthenticatedUser(sc), taps, organizationId, tenantId)
        );

        return Response.ok(BanditDetectionsDeletedResponse.create(deleted)).build();
    }

    private List<UUID> accessibleTaps(SecurityContext sc, UUID organizationId, UUID tenantId) {
        return nzyme.getTapManager().allTapUUIDsAccessibleByUser(getAuthenticatedUser(sc), organizationId, tenantId);
    }

    private BanditDetectionResponse toResponse(BanditDetections.Detection detection,
                                               List<UUID> tapUuids,
                                               UUID organizationId,
                                               UUID tenantId,
                                               List<BanditExclusions.Exclusion> exclusions,
                                               @Nullable Integer senderCount) {
        boolean defined = nzyme.getDot11().bandits()
                .defined(detection.banditSource(), detection.banditId(), organizationId, tenantId);
        boolean detected = nzyme.getDot11().bandits()
                .detects(detection.banditSource(), organizationId, tenantId);
        boolean enabled = nzyme.getDot11().bandits()
                .enabled(detection.banditSource(), detection.banditId(), organizationId, tenantId);
        List<BanditDetectionExclusionResponse> excludedBy = exclusions.stream()
                .map(e -> BanditDetectionExclusionResponse.create(e.uuid(), e.name()))
                .toList();

        return BanditDetectionResponse.create(
                detection.uuid(),
                detection.banditSource().name(),
                detection.banditSource().title(),
                detection.banditId(),
                detection.banditName(),
                buildMacResponse(detection.bssid(), tapUuids, organizationId, tenantId),
                detection.deviceId(),
                detection.deviceName(),
                detection.ruleId(),
                detection.ssids(),
                detection.firstSeen(),
                detection.lastSeen(),
                defined && detected && enabled && excludedBy.isEmpty()
                        && detection.lastSeen().isAfter(DateTime.now().minusMinutes(BanditDetections.ACTIVE_MINUTES)),
                defined,
                detected,
                enabled,
                excludedBy,
                detection.tapCount(),
                detection.signalStrength(),
                senderCount
        );
    }

    static BanditEvidenceResponse evidence(BanditMatcher.Evidence evidence) {
        return BanditEvidenceResponse.create(
                evidence.observable(),
                BanditObservable.ofKey(evidence.observable()).map(BanditObservable::title).orElse(evidence.observable()),
                evidence.match(),
                BanditMatchType.ofKey(evidence.match()).map(BanditMatchType::title).orElse(evidence.match()),
                evidence.value(),
                evidence.observed()
        );
    }

}
