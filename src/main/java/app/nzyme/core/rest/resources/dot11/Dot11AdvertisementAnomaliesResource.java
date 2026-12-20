package app.nzyme.core.rest.resources.dot11;

import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.dot11.advertisements.AdvertisementAnomalies;
import app.nzyme.core.dot11.advertisements.AdvertisementAnomalyDetector;
import app.nzyme.core.dot11.advertisements.AdvertisementDetectionRegistryKeys;
import app.nzyme.core.dot11.advertisements.AdvertisementExclusions;
import app.nzyme.core.registry.RegistryChangeValidator;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.requests.GenericConfigurationUpdateRequest;
import app.nzyme.core.rest.requests.UUIDListRequest;
import app.nzyme.core.rest.responses.dot11.Dot11MacLinkMetadataResponse;
import app.nzyme.core.dot11.advertisements.AdvertisementAnomalyType;
import app.nzyme.core.util.Tools;
import app.nzyme.core.rest.responses.dot11.advertisements.*;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.plugin.RegistryKey;
import app.nzyme.plugin.rest.configuration.ConfigurationEntryResponse;
import app.nzyme.plugin.rest.configuration.ConfigurationEntryValueType;
import app.nzyme.plugin.rest.security.PermissionLevel;
import app.nzyme.plugin.rest.security.RESTSecured;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Nullable;
import jakarta.validation.Valid;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.joda.time.DateTime;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Path("/api/dot11/advertisements/anomalies")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Advertisement Anomalies", description = "A BSSID normally advertises one SSID in its beacons "
        + "and probe responses. Nzyme records an anomaly when a tap sees one BSSID advertise several SSIDs within 15 "
        + "minutes, as KARMA and MANA attack tools do when they answer for the network names that clients ask for. "
        + "An anomaly stays open while the BSSID keeps advertising several SSIDs and holds the SSIDs, the clients "
        + "that asked for them before, the clients that were answered and the clients that connected. A second "
        + "type, the beacon swarm, is recorded when a tap sees many BSSIDs for the first time within 15 "
        + "minutes: 10 networks of one fingerprint, 25 networks of any fingerprint, or 40 BSSIDs of one "
        + "fingerprint whatever their SSIDs, by default. It has no BSSID of its own and holds its networks with "
        + "their BSSIDs and the clients that tried to connect to them. Anomalies are "
        + "recorded per tap and are retention cleaned with the other WiFi data. Detection runs every minute, looks "
        + "at the 50 BSSIDs with the most SSIDs per tap and records at most 200 new anomalies per run and tenant. "
        + "Advertisement exclusions leave out a BSSID or a fingerprint.")
public class Dot11AdvertisementAnomaliesResource extends Dot11BssidScopedResource {

    private static final String MANAGE_PERMISSION = "dot11_monitoring_manage";

    private static final int MAX_PAGE_SIZE = 250;
    private static final int MAX_SSID_PAGE_SIZE = 100;
    private static final int MAX_SHOWN_BSSIDS = 100;
    private static final int MAX_FINGERPRINTS = 25;

    private static final String FILTERS_DESCRIPTION = "JSON encoded filter definition as produced by the web interface filter builder. Fields: anomaly_type, bssid, ssid, ssid_count, fingerprint.";
    private static final String TAPS_DESCRIPTION = "Comma separated list of tap UUIDs to include, or * for all taps the user can access. Without it, the result is empty.";
    private static final String BSSIDS_DESCRIPTION = "Comma separated list of BSSIDs, at most 1,000. Narrows the result to anomalies of these BSSIDs.";

    private static final int MAX_BSSIDS_PARAMETER = 1000;

    @GET
    @Operation(operationId = "findAdvertisementAnomalies", summary = "List advertisement anomalies",
            description = "Returns the anomalies that were going on at any point inside the time range, with the "
                    + "number of anomalies per type. Sorts by the time an anomaly was last seen, descending, unless "
                    + "you pass a sorting column and direction. An anomaly lists up to 5 of its SSIDs. It records "
                    + "at most 512 SSIDs and 256 clients, the limits are part of every anomaly. A count that has "
                    + "reached its limit stands for that many or more. A beacon swarm "
                    + "has no BSSID of its own: it has the number of BSSIDs and fingerprints of its networks, and "
                    + "it is found by any of those BSSIDs when the list is restricted to BSSIDs. After its first "
                    + "1,024 BSSIDs (bssid_limit), at most 8 more are recorded per network. A run looks at the "
                    + "2,000 newest BSSIDs of a tap, so the peak of a beacon swarm does not go above that "
                    + "(peak_limit). The list can be restricted to at most 1,000 BSSIDs.")
    @ApiResponse(responseCode = "200", description = "Anomalies found.",
            content = @Content(schema = @Schema(implementation = AdvertisementAnomalyListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown sorting column or direction, page size above 250, an entry of bssids that is not a MAC address, or more than 1,000 BSSIDs.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response findAll(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                            @Parameter(description = FILTERS_DESCRIPTION) @QueryParam("filters") String filtersParameter,
                            @Parameter(description = TAPS_DESCRIPTION) @QueryParam("taps") String taps,
                            @Parameter(description = BSSIDS_DESCRIPTION) @QueryParam("bssids") @Nullable String bssidsParam,
                            @Parameter(description = "Sorting column: ANOMALY_TYPE, BSSID, SSID_COUNT, FIRST_SEEN or LAST_SEEN. Omit to sort by LAST_SEEN.") @QueryParam("order_column") @Nullable String orderColumnParam,
                            @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                            @Parameter(description = "Page size. Cannot exceed 250.") @QueryParam("limit") int limit,
                            @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = tapsOfTenant(authenticatedUser, taps, organizationId, tenantId);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        if (limit > MAX_PAGE_SIZE || limit < 0 || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        AdvertisementAnomalies.OrderColumn orderColumn = AdvertisementAnomalies.OrderColumn.LAST_SEEN;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = AdvertisementAnomalies.OrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        List<String> bssids = resolveBssids(authenticatedUser, bssidsParam, null).bssids();
        if (!validBssids(bssids)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        AdvertisementAnomalies anomalies = nzyme.getDot11().advertisementAnomalies();
        long total = anomalies.count(timeRange, filters, bssids, tapUuids);

        List<AdvertisementAnomalyTypeCountResponse> types = Lists.newArrayList();
        for (AdvertisementAnomalies.TypeCount count : anomalies.countByType(timeRange, filters, bssids, tapUuids)) {
            types.add(AdvertisementAnomalyTypeCountResponse.create(
                    count.type().name(), count.type().getTitle(), count.anomalies()
            ));
        }

        Map<UUID, String> tapNames = Maps.newHashMap();
        List<AdvertisementAnomalyDetailsResponse> result = Lists.newArrayList();
        for (AdvertisementAnomalies.Anomaly anomaly : anomalies.findAll(
                timeRange, filters, bssids, tapUuids, orderColumn, orderDirection, limit, offset)) {
            result.add(toResponse(anomaly, tapUuids, tapNames, organizationId, tenantId));
        }

        return Response.ok(AdvertisementAnomalyListResponse.create(total, types, result)).build();
    }

    @GET
    @Path("/histogram")
    @Operation(operationId = "findAdvertisementAnomaliesHistogram", summary = "Get advertisement anomaly histogram",
            description = "Returns an object keyed by bucket timestamp with the number of anomalies that were first "
                    + "seen in each bucket, in total and per type. The bucket size is chosen automatically from "
                    + "the time range.")
    @ApiResponse(responseCode = "200", description = "Histogram found. The response is an object keyed by bucket timestamp.",
            content = @Content(schema = @Schema(implementation = Object.class)))
    @ApiResponse(responseCode = "400", description = "An entry of bssids that is not a MAC address, or more than 1,000 BSSIDs.", content = @Content)
    public Response histogram(@Parameter(hidden = true) @Context SecurityContext sc,
                              @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                              @Parameter(description = FILTERS_DESCRIPTION) @QueryParam("filters") String filtersParameter,
                              @Parameter(description = TAPS_DESCRIPTION) @QueryParam("taps") String taps,
                              @Parameter(description = BSSIDS_DESCRIPTION) @QueryParam("bssids") @Nullable String bssidsParam) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        List<String> bssids = resolveBssids(authenticatedUser, bssidsParam, null).bssids();
        if (!validBssids(bssids)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Map<DateTime, Map<String, Long>> buckets = Maps.newTreeMap();
        for (AdvertisementAnomalies.HistogramBucket bucket : nzyme.getDot11().advertisementAnomalies().histogram(
                timeRange, Bucketing.getConfig(timeRange), filters, bssids, tapUuids)) {
            buckets.computeIfAbsent(bucket.bucket(), b -> Maps.newTreeMap())
                    .put(bucket.type().name(), bucket.anomalies());
        }

        Map<DateTime, AdvertisementAnomalyHistogramValueResponse> response = Maps.newTreeMap();
        buckets.forEach((bucket, types) -> response.put(bucket, AdvertisementAnomalyHistogramValueResponse.create(
                bucket, types.values().stream().mapToLong(Long::longValue).sum(), types
        )));

        return Response.ok(response).build();
    }

    @GET
    @Path("/show/{uuid}")
    @Operation(operationId = "findAdvertisementAnomaly", summary = "Get an advertisement anomaly",
            description = "Returns one anomaly. It is only found if a tap of the passed tenant that the calling "
                    + "user can access recorded it. An anomaly of one BSSID has the exclusion for that BSSID, if "
                    + "there is one. A beacon swarm has up to 25 fingerprints of its networks, those with the "
                    + "most networks first, each with its exclusion, if there is one.")
    @ApiResponse(responseCode = "200", description = "Anomaly found.",
            content = @Content(schema = @Schema(implementation = AdvertisementAnomalyDetailsResponse.class)))
    @ApiResponse(responseCode = "404", description = "Anomaly, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response findOne(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "Anomaly UUID.") @PathParam("uuid") UUID uuid) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<UUID> tapUuids = nzyme.getTapManager()
                .allTapUUIDsAccessibleByUser(getAuthenticatedUser(sc), organizationId, tenantId);

        Optional<AdvertisementAnomalies.Anomaly> anomaly = nzyme.getDot11().advertisementAnomalies()
                .findOne(uuid, tapUuids);
        if (anomaly.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(toResponse(anomaly.get(), tapUuids, Maps.newHashMap(), organizationId, tenantId, true))
                .build();
    }

    @GET
    @Path("/show/{uuid}/ssids")
    @Operation(operationId = "findAdvertisementAnomalySsids", summary = "List the SSIDs of an advertisement anomaly",
            description = "Returns the SSIDs the BSSID advertised during the anomaly, oldest first, at most 512. "
                    + "Each SSID has the first time the tap recorded the BSSID advertising it, as far back as "
                    + "WiFi data is retained. For an SSID that the BSSID began to advertise with the anomaly, the "
                    + "response lists up to 10 clients the tap recorded asking for that SSID in the 60 minutes "
                    + "before, and their total number. For an SSID that the BSSID advertised before the anomaly, "
                    + "those fields are null. Whether an SSID is monitored or approved is the current state. "
                    + "For a beacon swarm, every SSID is one of its networks, with the number of BSSIDs recorded "
                    + "for it and up to 100 of them, their fingerprint and the range of their signal strength, and the clients that asked "
                    + "for it in the 60 minutes before the network appeared.")
    @ApiResponse(responseCode = "200", description = "SSIDs found.",
            content = @Content(schema = @Schema(implementation = AdvertisementAnomalySsidListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Page size above 100.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Anomaly, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response ssids(@Parameter(hidden = true) @Context SecurityContext sc,
                          @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                          @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                          @Parameter(description = "Anomaly UUID.") @PathParam("uuid") UUID uuid,
                          @Parameter(description = "Page size. Cannot exceed 100.") @QueryParam("limit") int limit,
                          @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (limit > MAX_SSID_PAGE_SIZE || limit < 0 || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        List<UUID> tapUuids = nzyme.getTapManager()
                .allTapUUIDsAccessibleByUser(getAuthenticatedUser(sc), organizationId, tenantId);

        AdvertisementAnomalies anomalies = nzyme.getDot11().advertisementAnomalies();
        Optional<AdvertisementAnomalies.Anomaly> anomaly = anomalies.findOne(uuid, tapUuids);
        if (anomaly.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        AdvertisementAnomalies.Anomaly a = anomaly.get();
        List<UUID> anomalyTap = List.of(a.tapUuid());
        DateTime appearedSince = a.firstSeen().minusMinutes(AdvertisementAnomalyDetector.WINDOW_MINUTES);
        Map<String, Dot11MacLinkMetadataResponse> clients = Maps.newHashMap();

        List<AdvertisementAnomalySsidDetailsResponse> ssids = Lists.newArrayList();
        for (AdvertisementAnomalies.Ssid s : anomalies.findSsids(a.id(), organizationId, tenantId, limit, offset)) {
            List<Dot11MacLinkMetadataResponse> requestedBy = null;
            if (s.requestedBy() != null) {
                requestedBy = Lists.newArrayList();
                for (String client : s.requestedBy()) {
                    requestedBy.add(clients.computeIfAbsent(client,
                            mac -> buildMacResponse(mac, anomalyTap, organizationId, tenantId)));
                }
            }

            List<Dot11MacLinkMetadataResponse> bssids = null;
            if (s.bssids() != null) {
                bssids = Lists.newArrayList();
                for (String bssid : s.bssids().subList(0, Math.min(s.bssids().size(), MAX_SHOWN_BSSIDS))) {
                    bssids.add(clients.computeIfAbsent(bssid,
                            mac -> buildMacResponse(mac, anomalyTap, organizationId, tenantId)));
                }
            }

            ssids.add(AdvertisementAnomalySsidDetailsResponse.create(
                    s.ssid(),
                    s.firstSeen(),
                    s.lastSeen(),
                    s.beaconFrames(),
                    s.probeResponseFrames(),
                    s.firstAdvertised(),
                    !s.firstAdvertised().isBefore(appearedSince),
                    requestedBy,
                    s.requestedByCount(),
                    s.monitoredNetworkUuid(),
                    s.monitoredNetworkUuid() != null,
                    s.isApproved(),
                    bssids,
                    s.bssids() == null ? null : s.bssids().size(),
                    s.fingerprint(),
                    s.signalStrengthMin(),
                    s.signalStrengthMax()
            ));
        }

        return Response.ok(AdvertisementAnomalySsidListResponse.create(anomalies.countSsids(a.id()), ssids)).build();
    }

    @GET
    @Path("/show/{uuid}/clients")
    @Operation(operationId = "findAdvertisementAnomalyClients", summary = "List the clients of an advertisement anomaly",
            description = "Returns the clients the BSSID sent probe responses to during the anomaly and the clients "
                    + "that sent it data frames, at most 256. Clients that sent data frames come first, then those "
                    + "with the most probe responses. A client lists up to 16 SSIDs it was answered with, and up to "
                    + "16 SSIDs of the anomaly it is recorded as having asked for before. For a beacon swarm, the "
                    + "clients that sent authentication, association or data frames to one of its networks come "
                    + "first, with the number of authentication and association frames and up to 16 of the "
                    + "networks they went for.")
    @ApiResponse(responseCode = "200", description = "Clients found.",
            content = @Content(schema = @Schema(implementation = AdvertisementAnomalyClientListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Page size above 250.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Anomaly, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response clients(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "Anomaly UUID.") @PathParam("uuid") UUID uuid,
                            @Parameter(description = "Page size. Cannot exceed 250.") @QueryParam("limit") int limit,
                            @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (limit > MAX_PAGE_SIZE || limit < 0 || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        List<UUID> tapUuids = nzyme.getTapManager()
                .allTapUUIDsAccessibleByUser(getAuthenticatedUser(sc), organizationId, tenantId);

        AdvertisementAnomalies anomalies = nzyme.getDot11().advertisementAnomalies();
        Optional<AdvertisementAnomalies.Anomaly> anomaly = anomalies.findOne(uuid, tapUuids);
        if (anomaly.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<UUID> anomalyTap = List.of(anomaly.get().tapUuid());

        List<AdvertisementAnomalyClientDetailsResponse> clients = Lists.newArrayList();
        for (AdvertisementAnomalies.Client c : anomalies.findClients(anomaly.get().id(), limit, offset)) {
            clients.add(AdvertisementAnomalyClientDetailsResponse.create(
                    buildMacResponse(c.clientMac(), anomalyTap, organizationId, tenantId),
                    c.answeredFrames(),
                    c.answeredSsids(),
                    c.requestedSsids(),
                    c.requestedSsidCount(),
                    c.txFrames(),
                    c.rxFrames(),
                    c.firstSeen(),
                    c.lastSeen(),
                    c.connectionFrames(),
                    c.connectedSsids()
            ));
        }

        return Response.ok(AdvertisementAnomalyClientListResponse.create(
                anomalies.countClients(anomaly.get().id()), clients
        )).build();
    }

    @DELETE
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{uuid}")
    @Operation(operationId = "deleteAdvertisementAnomaly", summary = "Delete an advertisement anomaly",
            description = "Deletes an anomaly with its SSIDs and clients. It is only deleted if a tap of the tenant "
                    + "that the calling user can access recorded it. The recorded WiFi data it was found in is "
                    + "kept, and alerts it raised stay. The detection looks at the last 15 minutes in every run, so "
                    + "an anomaly of a BSSID that advertised several SSIDs in that time is recorded again. The "
                    + "BSSIDs of a deleted beacon swarm count as known to the tap from then on and are not "
                    + "recorded as new again. Requires the dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Anomaly deleted.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Anomaly, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response delete(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                           @Parameter(description = "Anomaly UUID.") @PathParam("uuid") UUID uuid) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<UUID> tapUuids = nzyme.getTapManager()
                .allTapUUIDsAccessibleByUser(getAuthenticatedUser(sc), organizationId, tenantId);

        if (nzyme.getDot11().advertisementAnomalies().delete(List.of(uuid), tapUuids) == 0) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok().build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/many/delete")
    @Operation(operationId = "deleteAdvertisementAnomalies", summary = "Delete multiple advertisement anomalies",
            description = "Deletes every anomaly in the list that a tap of the tenant that the calling user can "
                    + "access recorded, with its SSIDs and clients. Other UUIDs are skipped. At most 250 UUIDs per "
                    + "call. The recorded WiFi data is kept, and alerts the anomalies raised stay. Requires the "
                    + "dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Anomalies deleted. The response has the number of deleted anomalies.",
            content = @Content(schema = @Schema(implementation = AdvertisementAnomaliesDeletedResponse.class)))
    @ApiResponse(responseCode = "400", description = "Missing request body, an empty entry or more than 250 UUIDs.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response deleteMany(@Parameter(hidden = true) @Context SecurityContext sc,
                               @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                               @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                               @RequestBody(description = "The UUIDs of the anomalies to delete.", required = true, content = @Content(mediaType = "application/json")) UUIDListRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null || req.uuids() == null || req.uuids().size() > MAX_PAGE_SIZE || req.uuids().contains(null)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        int deleted = nzyme.getDot11().advertisementAnomalies().delete(req.uuids(), nzyme.getTapManager()
                .allTapUUIDsAccessibleByUser(getAuthenticatedUser(sc), organizationId, tenantId));

        return Response.ok(AdvertisementAnomaliesDeletedResponse.create(deleted)).build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/filtered/delete")
    @Operation(operationId = "deleteFilteredAdvertisementAnomalies", summary = "Delete all matching advertisement anomalies",
            description = "Deletes every anomaly of the selected taps that was going on at any point inside the "
                    + "time range and matches the filters, not only the anomalies of one page, with their SSIDs and "
                    + "clients. The recorded WiFi data is kept, and alerts the anomalies raised stay. Requires the "
                    + "dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Matching anomalies deleted. The response has the number of deleted anomalies.",
            content = @Content(schema = @Schema(implementation = AdvertisementAnomaliesDeletedResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response deleteFiltered(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                   @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                   @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                   @Parameter(description = FILTERS_DESCRIPTION) @QueryParam("filters") String filtersParameter,
                                   @Parameter(description = TAPS_DESCRIPTION) @QueryParam("taps") String taps) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        int deleted = nzyme.getDot11().advertisementAnomalies().delete(
                parseTimeRangeQueryParameter(timeRangeParameter),
                parseFilters(filtersParameter, sc),
                tapsOfTenant(getAuthenticatedUser(sc), taps, organizationId, tenantId)
        );

        return Response.ok(AdvertisementAnomaliesDeletedResponse.create(deleted)).build();
    }

    @GET
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/configuration")
    @Operation(operationId = "findAdvertisementAnomalyDetectionConfiguration", summary = "Get the advertisement anomaly detection configuration of a tenant",
            description = "Returns the settings of the tenant in two groups: the detections, and the alerts that "
                    + "recorded anomalies raise. Requires the dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Configuration found.",
            content = @Content(schema = @Schema(implementation = AdvertisementDetectionConfigurationResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response getConfiguration(@Parameter(hidden = true) @Context SecurityContext sc,
                                     @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                     @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<ConfigurationEntryResponse> detections = Lists.newArrayList();
        detections.add(booleanEntry(AdvertisementDetectionRegistryKeys.MULTIPLE_SSIDS_ENABLED, "Multiple SSIDs detection enabled", organizationId, tenantId));
        detections.add(numberEntry(AdvertisementDetectionRegistryKeys.MULTIPLE_SSIDS_MINIMUM_SSIDS, "Multiple SSIDs: Minimum SSIDs within 15 minutes", organizationId, tenantId));

        detections.add(booleanEntry(AdvertisementDetectionRegistryKeys.BEACON_SWARM_ENABLED, "Beacon Swarm detection enabled", organizationId, tenantId));
        detections.add(numberEntry(AdvertisementDetectionRegistryKeys.BEACON_SWARM_MINIMUM_NETWORKS_OF_ONE_FINGERPRINT, "Beacon Swarm: Minimum new networks with the same fingerprint within 15 minutes", organizationId, tenantId));
        detections.add(numberEntry(AdvertisementDetectionRegistryKeys.BEACON_SWARM_MINIMUM_NETWORKS, "Beacon Swarm: Minimum new networks of any fingerprint within 15 minutes", organizationId, tenantId));
        detections.add(numberEntry(AdvertisementDetectionRegistryKeys.BEACON_SWARM_MINIMUM_BSSIDS_OF_ONE_FINGERPRINT, "Beacon Swarm: Minimum new BSSIDs with the same fingerprint within 15 minutes", organizationId, tenantId));

        List<ConfigurationEntryResponse> alerts = Lists.newArrayList();
        alerts.add(booleanEntry(AdvertisementDetectionRegistryKeys.ALERT_ON_MULTIPLE_SSIDS, "Alert on multiple SSIDs", organizationId, tenantId));
        alerts.add(booleanEntry(AdvertisementDetectionRegistryKeys.ALERT_ON_BEACON_SWARM, "Alert on beacon swarm", organizationId, tenantId));

        return Response.ok(AdvertisementDetectionConfigurationResponse.create(detections, alerts)).build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/configuration")
    @Operation(operationId = "updateAdvertisementAnomalyDetectionConfiguration", summary = "Update the advertisement anomaly detection configuration of a tenant",
            description = "Updates one or more settings of the tenant. Accepted keys are the keys returned by the "
                    + "configuration endpoint. A change applies from the next detection run, which looks at the "
                    + "last 15 minutes again, and does not touch recorded anomalies. Requires the "
                    + "dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Configuration updated.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The change is empty, contains a key that is not part of the detection configuration, or a value violates the constraints of its configuration key.", content = @Content)
    public Response setConfiguration(@Parameter(hidden = true) @Context SecurityContext sc,
                                     @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                     @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                     @RequestBody(description = "Map of configuration keys and their new values, wrapped in a change field.", required = true, content = @Content(mediaType = "application/json"))
                                     @Valid GenericConfigurationUpdateRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null || req.change() == null || req.change().isEmpty()) {
            return Response.status(422).build();
        }

        Optional<List<RegistryChangeValidator.Change>> changes = RegistryChangeValidator
                .allowing(AdvertisementDetectionRegistryKeys.ALL)
                .validate(req.change());

        if (changes.isEmpty()) {
            return Response.status(422).build();
        }

        // The constraints take any number, but the thresholds are read as whole numbers.
        for (RegistryChangeValidator.Change c : changes.get()) {
            boolean isThreshold = Arrays.stream(AdvertisementDetectionRegistryKeys.ALL)
                    .anyMatch(key -> key.key().equals(c.key()) && key.defaultValue().orElse("").matches("-?\\d+"));

            if (isThreshold && !c.value().matches("\\d{1,6}")) {
                return Response.status(422).build();
            }
        }

        for (RegistryChangeValidator.Change c : changes.get()) {
            nzyme.getDatabaseCoreRegistry().setValue(c.key(), c.value(), organizationId, tenantId);
        }

        return Response.ok().build();
    }

    private AdvertisementAnomalyDetailsResponse toResponse(AdvertisementAnomalies.Anomaly anomaly,
                                                           List<UUID> tapUuids,
                                                           Map<UUID, String> tapNames,
                                                           UUID organizationId,
                                                           UUID tenantId) {
        return toResponse(anomaly, tapUuids, tapNames, organizationId, tenantId, false);
    }

    private AdvertisementAnomalyDetailsResponse toResponse(AdvertisementAnomalies.Anomaly anomaly,
                                                           List<UUID> tapUuids,
                                                           Map<UUID, String> tapNames,
                                                           UUID organizationId,
                                                           UUID tenantId,
                                                           boolean withExclusions) {
        String tapName = tapNames.computeIfAbsent(anomaly.tapUuid(), uuid ->
                nzyme.getTapManager().findTap(uuid).map(Tap::name).orElse(null));

        AdvertisementExclusionReferenceResponse exclusion = null;
        List<AdvertisementAnomalyFingerprintResponse> fingerprints = null;
        if (withExclusions) {
            AdvertisementExclusions exclusions = nzyme.getDot11().advertisementExclusions();

            if (anomaly.bssid() != null) {
                exclusion = reference(exclusions.findByValues(List.of(anomaly.bssid()), List.of(),
                        organizationId, tenantId).get(anomaly.bssid()));
            } else {
                List<AdvertisementAnomalies.FingerprintCount> counts = nzyme.getDot11().advertisementAnomalies()
                        .findFingerprints(anomaly.id(), MAX_FINGERPRINTS);
                Map<String, AdvertisementExclusions.Exclusion> existing = exclusions.findByValues(List.of(),
                        counts.stream().map(AdvertisementAnomalies.FingerprintCount::fingerprint).toList(),
                        organizationId, tenantId);

                fingerprints = Lists.newArrayList();
                for (AdvertisementAnomalies.FingerprintCount count : counts) {
                    fingerprints.add(AdvertisementAnomalyFingerprintResponse.create(count.fingerprint(),
                            count.networks(), count.bssids(), reference(existing.get(count.fingerprint()))));
                }
            }
        }

        return AdvertisementAnomalyDetailsResponse.create(
                anomaly.uuid(),
                anomaly.tapUuid(),
                tapName,
                anomaly.type().name(),
                anomaly.type().getTitle(),
                anomaly.bssid() == null ? null : buildMacResponse(anomaly.bssid(), tapUuids, organizationId, tenantId),
                anomaly.firstSeen(),
                anomaly.lastSeen(),
                anomaly.lastSeen().isAfter(DateTime.now().minusMinutes(AdvertisementAnomalyDetector.WINDOW_MINUTES)),
                anomaly.ssidCount(),
                anomaly.requestedSsidCount(),
                anomaly.peak(),
                anomaly.threshold(),
                anomaly.beaconFrames(),
                anomaly.probeResponseFrames(),
                anomaly.droppedSsidFrames(),
                anomaly.clientCount(),
                anomaly.sampleSsids(),
                AdvertisementAnomalyDetector.MAX_SSIDS,
                AdvertisementAnomalyDetector.MAX_CLIENTS,
                anomaly.bssidCount(),
                anomaly.fingerprintCount(),
                anomaly.detectionRule() == null ? null : anomaly.detectionRule().name(),
                AdvertisementAnomalyDetector.MAX_BSSIDS,
                anomaly.type() == AdvertisementAnomalyType.BEACON_SWARM
                        ? AdvertisementAnomalyDetector.MAX_NEW_BSSIDS_PER_RUN : null,
                exclusion,
                fingerprints
        );
    }

    private static boolean validBssids(@Nullable List<String> bssids) {
        return bssids == null
                || (bssids.size() <= MAX_BSSIDS_PARAMETER && bssids.stream().allMatch(Tools::isValidMacAddress));
    }

    @Nullable
    private static AdvertisementExclusionReferenceResponse reference(@Nullable AdvertisementExclusions.Exclusion e) {
        return e == null ? null : AdvertisementExclusionReferenceResponse.create(e.uuid(), e.name(), e.enabled());
    }

    private ConfigurationEntryResponse booleanEntry(RegistryKey key, String title, UUID organizationId, UUID tenantId) {
        return ConfigurationEntryResponse.create(
                key.key(),
                title,
                nzyme.getDot11().advertisementAnomalies().booleanValue(key, organizationId, tenantId),
                ConfigurationEntryValueType.BOOLEAN,
                key.defaultValue().orElse(null),
                key.constraints().orElse(Collections.emptyList()),
                null
        );
    }

    private ConfigurationEntryResponse numberEntry(RegistryKey key, String title, UUID organizationId, UUID tenantId) {
        return ConfigurationEntryResponse.create(
                key.key(),
                title,
                nzyme.getDot11().advertisementAnomalies().intValue(key, organizationId, tenantId),
                ConfigurationEntryValueType.NUMBER,
                key.defaultValue().orElse(null),
                key.constraints().orElse(Collections.emptyList()),
                null
        );
    }

}
