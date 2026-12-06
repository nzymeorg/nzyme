package app.nzyme.core.rest.resources.ethernet;

import app.nzyme.core.ethernet.l4.tcp.TcpSignature;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.db.AssetEntry;
import app.nzyme.core.context.db.MacAddressContextEntry;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.generic.AggregationPage;
import app.nzyme.core.database.generic.L4AddressDataAddressNumberNumberAggregationResult;
import app.nzyme.core.database.generic.NumberNumberNumberAggregationResult;
import app.nzyme.core.database.generic.StringNumberNumberAggregationResult;
import app.nzyme.core.database.generic.ThreeColumnWithKeyHistogramOrderColumn;
import app.nzyme.core.ethernet.CIDR;
import app.nzyme.core.ethernet.EthernetRegistryKeys;
import app.nzyme.core.ethernet.InternalAddresses;
import app.nzyme.core.ethernet.L4Type;
import app.nzyme.core.ethernet.l4.L4;
import app.nzyme.core.ethernet.l4.db.L4Numbers;
import app.nzyme.core.ethernet.l4.db.L4Session;
import app.nzyme.core.ethernet.l4.db.L4SessionsTimelineBucket;
import app.nzyme.core.ethernet.l4.db.L4StatisticsBucket;
import app.nzyme.core.registry.RegistryChangeValidator;
import app.nzyme.core.rest.RestHelpers;
import app.nzyme.core.rest.requests.GenericConfigurationUpdateRequest;
import app.nzyme.core.rest.requests.InternalNetworksUpdateRequest;
import app.nzyme.core.rest.TapDataHandlingResource;
import app.nzyme.core.rest.responses.ethernet.*;
import app.nzyme.core.rest.responses.ethernet.l4.L4ConfigurationResponse;
import app.nzyme.core.rest.responses.ethernet.l4.L4NumbersResponse;
import app.nzyme.core.rest.responses.ethernet.l4.L4TapSettingsResponse;
import app.nzyme.core.rest.responses.ethernet.l4.L4SessionDetailsResponse;
import app.nzyme.core.rest.responses.ethernet.l4.L4SessionsListResponse;
import app.nzyme.core.rest.responses.ethernet.l4.L4SessionsTimelineBucketResponse;
import app.nzyme.core.rest.responses.ethernet.l4.L4SessionsTimelineResponse;
import app.nzyme.core.rest.responses.ethernet.l4.L4StatisticsBucketResponse;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.rest.responses.shared.*;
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
import com.google.common.net.InetAddresses;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Nullable;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.joda.time.DateTime;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static app.nzyme.core.rest.RestHelpers.macContextEntryToResponse;

@Path("/api/ethernet/l4")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "L4", description = "Layer 4 traffic that taps recorded on the Ethernet network. Nzyme reassembles "
        + "TCP sessions and groups UDP traffic into conversations, and reports both as sessions with traffic "
        + "statistics and histograms of the busiest addresses, MAC addresses and ports.")
public class L4Resource extends TapDataHandlingResource  {

    private static final RegistryKey[] CONFIGURATION_KEYS = {
            EthernetRegistryKeys.CGNAT_IS_INTERNAL,
            EthernetRegistryKeys.LEARN_INTERNAL_NETWORKS
    };

    @Inject
    private NzymeNode nzyme;

    @GET
    @RESTSecured(PermissionLevel.ORGADMINISTRATOR)
    @Path("/organization/{organization_id}/tenant/{tenant_id}/configuration")
    @Operation(operationId = "findL4Configuration", summary = "Get the TCP/UDP configuration of a tenant",
            description = "Returns whether addresses of the carrier-grade NAT range 100.64.0.0/10 are recorded as "
                    + "internal addresses, and the networks that are recorded as internal in addition to the "
                    + "private, unique local and link-local ranges: the configured ones, and the IPv6 prefixes "
                    + "that were learned from the advertisements of trusted routers, up to the returned limit. "
                    + "Requires organization "
                    + "administrator permissions.")
    @ApiResponse(responseCode = "200", description = "Configuration found.",
            content = @Content(schema = @Schema(implementation = L4ConfigurationResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response getConfiguration(@Parameter(hidden = true) @Context SecurityContext sc,
                                     @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                     @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        RegistryKey key = EthernetRegistryKeys.CGNAT_IS_INTERNAL;
        RegistryKey learn = EthernetRegistryKeys.LEARN_INTERNAL_NETWORKS;
        InternalAddresses.Rules rules = nzyme.getEthernet().internalAddresses().read(organizationId, tenantId);

        return Response.ok(L4ConfigurationResponse.create(
                ConfigurationEntryResponse.create(
                        key.key(),
                        "Treat CGNAT addresses (" + InternalAddresses.CGNAT_NETWORK + ") as internal",
                        rules.cgnatIsInternal(),
                        ConfigurationEntryValueType.BOOLEAN,
                        key.defaultValue().orElse(null),
                        key.requiresRestart(),
                        key.constraints().orElse(Collections.emptyList()),
                        "ethernet-l4-config"
                ),
                networkStrings(rules.internalNetworks()),
                InternalAddresses.MAX_INTERNAL_NETWORKS,
                ConfigurationEntryResponse.create(
                        learn.key(),
                        "Learn internal IPv6 networks from trusted routers",
                        nzyme.getEthernet().internalAddresses().learnsNetworks(organizationId, tenantId),
                        ConfigurationEntryValueType.BOOLEAN,
                        learn.defaultValue().orElse(null),
                        learn.requiresRestart(),
                        learn.constraints().orElse(Collections.emptyList()),
                        "ethernet-l4-config"
                ),
                networkStrings(rules.learnedNetworks()),
                InternalAddresses.MAX_LEARNED_NETWORKS,
                nzyme.getEthernet().internalAddressRewrites().countPending(organizationId, tenantId)
        )).build();
    }

    @GET
    @RESTSecured(PermissionLevel.ORGADMINISTRATOR)
    @Path("/organization/{organization_id}/tenant/{tenant_id}/configuration/taps")
    @Operation(operationId = "findL4TapSettings", summary = "List taps of a tenant that are configured differently",
            description = "Taps have cgnat_is_internal and internal_networks options of their own, which should "
                    + "have the values of the tenant. Returns the taps of the tenant that reported another value "
                    + "for one of them, the values of the tenant and the number of taps that were compared. A tap "
                    + "that reports no value counts with the default, false and no networks. Deleted taps are "
                    + "left out. Requires organization administrator permissions.")
    @ApiResponse(responseCode = "200", description = "Taps compared.",
            content = @Content(schema = @Schema(implementation = L4TapSettingsResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response getTapSettings(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                   @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        InternalAddresses.Rules rules = nzyme.getEthernet().internalAddresses().read(organizationId, tenantId);
        Set<CIDR> networks = Set.copyOf(rules.internalNetworks());

        List<Tap> taps = nzyme.getTapManager().findAllTapsOfTenant(organizationId, tenantId);
        List<L4TapSettingsResponse.TapSetting> different = Lists.newArrayList();
        for (Tap tap : taps) {
            InternalAddresses.Rules tapRules = InternalAddresses.tapSettings(tap.configuration());
            boolean cgnatDiffers = tapRules.cgnatIsInternal() != rules.cgnatIsInternal();
            boolean networksDiffer = !Set.copyOf(tapRules.internalNetworks()).equals(networks);

            if (cgnatDiffers || networksDiffer) {
                different.add(L4TapSettingsResponse.TapSetting.create(
                        tap.uuid(),
                        tap.name(),
                        tapRules.cgnatIsInternal(),
                        cgnatDiffers,
                        networkStrings(tapRules.internalNetworks()),
                        networksDiffer
                ));
            }
        }

        return Response.ok(L4TapSettingsResponse.create(
                rules.cgnatIsInternal(), networkStrings(rules.internalNetworks()), taps.size(), different
        )).build();
    }

    @PUT
    @RESTSecured(PermissionLevel.ORGADMINISTRATOR)
    @Path("/organization/{organization_id}/tenant/{tenant_id}/configuration/internal-networks")
    @Operation(operationId = "updateL4InternalNetworks", summary = "Replace the internal networks of a tenant",
            description = "Sets the networks that are recorded as internal in addition to the private, unique "
                    + "local and link-local ranges, for example the global IPv6 prefix of a site. The list replaces "
                    + "the current one. A change also applies to stored records, which are updated in the background. Requires organization "
                    + "administrator permissions.")
    @ApiResponse(responseCode = "200", description = "Internal networks replaced.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "A network is not in CIDR notation, has host bits set or is too wide, or there are too many networks.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response setInternalNetworks(@Parameter(hidden = true) @Context SecurityContext sc,
                                        @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                        @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                        @Valid InternalNetworksUpdateRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<CIDR> networks;
        try {
            networks = InternalAddresses.validateNetworks(req == null ? null : req.networks());
        } catch (IllegalArgumentException e) {
            return Response.status(422).entity(ErrorResponse.create(e.getMessage())).build();
        }

        InternalAddresses.Rules before = nzyme.getEthernet().internalAddresses().read(organizationId, tenantId);

        nzyme.getDatabaseCoreRegistry().setValue(
                EthernetRegistryKeys.INTERNAL_NETWORKS.key(),
                InternalAddresses.serializeNetworks(networks),
                organizationId,
                tenantId
        );

        nzyme.getEthernet().internalAddresses().applyChange(before, organizationId, tenantId);

        return Response.ok().build();
    }

    @PUT
    @RESTSecured(PermissionLevel.ORGADMINISTRATOR)
    @Path("/organization/{organization_id}/tenant/{tenant_id}/configuration")
    @Operation(operationId = "updateL4Configuration", summary = "Update the TCP/UDP configuration of a tenant",
            description = "Updates one or more TCP/UDP settings of the tenant. Accepted keys are the keys returned "
                    + "by the configuration endpoint. A change also applies to stored records, which are updated in the background. Requires "
                    + "organization administrator permissions.")
    @ApiResponse(responseCode = "200", description = "Configuration updated.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The change is empty, contains an unknown key, or a value violates the constraints of its configuration key.", content = @Content)
    public Response setConfiguration(@Parameter(hidden = true) @Context SecurityContext sc,
                                     @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                     @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                     @Valid GenericConfigurationUpdateRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null || req.change().isEmpty()) {
            return Response.status(422).build();
        }

        Optional<List<RegistryChangeValidator.Change>> changes = RegistryChangeValidator
                .allowing(CONFIGURATION_KEYS)
                .validate(req.change());

        if (changes.isEmpty()) {
            return Response.status(422).build();
        }

        InternalAddresses internalAddresses = nzyme.getEthernet().internalAddresses();
        InternalAddresses.Rules before = internalAddresses.read(organizationId, tenantId);

        for (RegistryChangeValidator.Change c : changes.get()) {
            nzyme.getDatabaseCoreRegistry().setValue(c.key(), c.value(), organizationId, tenantId);
        }

        internalAddresses.syncLearnedNetworks(organizationId, tenantId);
        internalAddresses.applyChange(before, organizationId, tenantId);

        return Response.ok().build();
    }

    private static List<String> networkStrings(List<CIDR> networks) {
        return networks.stream().map(CIDR::toString).toList();
    }

    @GET
    @Path("/sessions")
    @Operation(operationId = "findL4Sessions", summary = "List TCP and UDP sessions",
            description = "Returns all layer 4 sessions in the time range, most recent segment first by default. "
                    + "Source and destination addresses are enriched with asset, context and geo information. Each "
                    + "session carries its state and the tags Nzyme assigned to it, for example SSH or HTTP. A TCP "
                    + "session is only recorded if a tap observed its initial SYN. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Sessions found.",
            content = @Content(schema = @Schema(implementation = L4SessionsListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown sorting column or direction.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response allSessions(@Parameter(hidden = true) @Context SecurityContext sc,
                                @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") String timeRangeParameter,
                                @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                @Parameter(description = "Sorting column. Defaults to the time of the most recent segment.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        L4.OrderColumn orderColumn = L4.OrderColumn.MOST_RECENT_SEGMENT_TIME;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = L4.OrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        long total = nzyme.getEthernet().l4().countAllSessions(timeRange, filters, taps);

        List<L4SessionDetailsResponse> sessions = Lists.newArrayList();
        for (L4Session session : nzyme.getEthernet().l4()
                .findAllSessions(timeRange, filters, limit, offset, orderColumn, orderDirection, taps)) {
            sessions.add(buildSessionDetailsResponse(organizationId, tenantId, session));
        }

        return Response.ok(L4SessionsListResponse.create(total, sessions)).build();
    }

    @GET
    @Path("/sessions/show/{type}/{session_key}/{start_time}")
    @Operation(operationId = "findL4Session", summary = "Get a TCP or UDP session",
            description = "Session keys are not unique over time, so the transport type and the session start time "
                    + "are part of the path. Pass the start time as an ISO 8601 timestamp.")
    @ApiResponse(responseCode = "200", description = "Session found.",
            content = @Content(schema = @Schema(implementation = L4SessionDetailsResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown transport type, or the start time is not a valid timestamp.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Session not found, or organization or tenant not accessible by the calling user.", content = @Content)
    public Response session(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Transport type, TCP or UDP.") @PathParam("type") String typeP,
                            @Parameter(description = "Session key.") @PathParam("session_key") String sessionKey,
                            @Parameter(description = "Start time of the session as an ISO 8601 timestamp.") @PathParam("start_time") String startTimeP,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        DateTime startTime;
        L4Type type;
        try {
            startTime = DateTime.parse(startTimeP);
            type = L4Type.valueOf(typeP.toUpperCase());
        } catch(IllegalArgumentException e) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Optional<L4Session> session = nzyme.getEthernet().l4().findSession(type, startTime, sessionKey, taps);

        if (session.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(buildSessionDetailsResponse(organizationId, tenantId, session.get())).build();
    }

    @GET
    @Path("/sessions/statistics")
    @Operation(operationId = "findL4SessionStatistics", summary = "Get TCP and UDP session statistics",
            description = "Returns an object with two fields. The statistics field maps each time bucket to its "
                    + "byte, segment, datagram and session counts, split by transport and by internal or external "
                    + "traffic. The numbers field holds the totals for the whole time range. The bucket size is "
                    + "chosen automatically from the time range.")
    @ApiResponse(responseCode = "200", description = "Statistics found.",
            content = @Content(schema = @Schema(implementation = Object.class)))
    public Response sessionsStatistics(@Parameter(hidden = true) @Context SecurityContext sc,
                                       @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                       @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Bucketing.BucketingConfiguration bucketing = Bucketing.getConfig(timeRange);

        Map<DateTime, L4StatisticsBucketResponse> statistics = Maps.newHashMap();
        for (L4StatisticsBucket b : nzyme.getEthernet().l4().getStatistics(timeRange, bucketing, taps)) {
            statistics.put(b.bucket(), L4StatisticsBucketResponse.create(
                    b.bytesRxTcp(),
                    b.bytesTxTcp(),
                    b.bytesRxInternalTcp(),
                    b.bytesTxInternalTcp(),
                    b.bytesRxUdp(),
                    b.bytesTxUdp(),
                    b.bytesRxInternalUdp(),
                    b.bytesTxInternalUdp(),
                    b.segmentsTcp(),
                    b.datagramsUdp(),
                    b.sessionsTcp(),
                    b.sessionsUdp(),
                    b.sessionsInternalTcp(),
                    b.sessionsInternalUdp()
            ));
        }

        L4Numbers totals = nzyme.getEthernet().l4().getTotals(timeRange, taps);
        L4NumbersResponse numbers = L4NumbersResponse.create(
                totals.bytesTcp(),
                totals.bytesInternalTcp(),
                totals.bytesUdp(),
                totals.bytesInternalUdp(),
                totals.segmentsTcp(),
                totals.datagramsUdp()
        );

        Map<String, Object> response = Maps.newHashMap();
        response.put("statistics", statistics);
        response.put("numbers", numbers);

        return Response.ok(response).build();
    }

    @GET
    @Path("/sessions/histograms/timeline")
    @Operation(operationId = "findL4SessionsTimeline", summary = "Get sessions and traffic over time",
            description = "Returns the number of sessions and the bytes they transferred per time bucket, limited "
                    + "to the sessions matching the filters. A session is placed in the bucket of its most recent "
                    + "activity. Buckets without sessions are included with zero values. The bucket size is chosen "
                    + "automatically from the time range.")
    @ApiResponse(responseCode = "200", description = "Timeline found.",
            content = @Content(schema = @Schema(implementation = L4SessionsTimelineResponse.class)))
    public Response sessionsTimeline(@Parameter(hidden = true) @Context SecurityContext sc,
                                     @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                     @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                     @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Bucketing.BucketingConfiguration bucketing = Bucketing.getConfig(timeRange);
        Filters filters = parseFilters(filtersParameter, sc);

        Map<DateTime, L4SessionsTimelineBucketResponse> buckets = Maps.newHashMap();
        for (L4SessionsTimelineBucket b : nzyme.getEthernet().l4()
                .getSessionsTimeline(timeRange, bucketing, filters, taps)) {
            buckets.put(b.bucket(), L4SessionsTimelineBucketResponse.create(b.sessions(), b.bytes()));
        }

        return Response.ok(L4SessionsTimelineResponse.create(buckets, bucketing.bucketSizeMs())).build();
    }

    private static final String[] DURATION_BUCKET_NAMES = {
            "Under 1 second", "1 to 10 seconds", "10 seconds to 1 minute", "1 to 10 minutes",
            "10 minutes to 1 hour", "Over 1 hour"
    };

    @GET
    @Path("/sessions/histograms/durations")
    @Operation(operationId = "findL4SessionDurations", summary = "Get session count per duration bucket",
            description = "Returns the number of sessions and their total bytes for each of six fixed duration "
                    + "buckets, from under one second to over one hour, limited to the sessions matching the "
                    + "filters. All buckets are returned, shortest first, including empty ones. The metadata of "
                    + "each bucket carries the boundary in milliseconds and the operator (smaller_than for the "
                    + "first bucket, greater_than otherwise) that a duration filter can be built from.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    public Response sessionDurations(@Parameter(hidden = true) @Context SecurityContext sc,
                                     @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                     @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                     @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        long[] sessions = new long[DURATION_BUCKET_NAMES.length];
        long[] bytes = new long[DURATION_BUCKET_NAMES.length];
        for (NumberNumberNumberAggregationResult bucket : nzyme.getEthernet().l4()
                .getDurationHistogram(timeRange, filters, taps)) {
            int idx = (int) bucket.key();
            sessions[idx] = bucket.value1();
            bytes[idx] = bucket.value2();
        }

        long[] bounds = L4.DURATION_BUCKET_UPPER_BOUNDS_MS;
        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (int i = 0; i < DURATION_BUCKET_NAMES.length; i++) {
            // The first bucket has no lower bound, so it filters for durations below its upper bound. All other
            // buckets filter for durations above their lower bound.
            Map<String, Object> metadata = Maps.newHashMap();
            metadata.put("filter_value_ms", i == 0 ? bounds[0] : bounds[i - 1]);
            metadata.put("filter_operator", i == 0 ? "smaller_than" : "greater_than");

            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(DURATION_BUCKET_NAMES[i], HistogramValueType.GENERIC, metadata),
                    HistogramValueStructureResponse.create(sessions[i], HistogramValueType.INTEGER, null),
                    HistogramValueStructureResponse.create(bytes[i], HistogramValueType.BYTES, null),
                    DURATION_BUCKET_NAMES[i]
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(values.size(), true, values)).build();
    }

    private static final int[] IP_VERSIONS = {4, 6};

    @GET
    @Path("/sessions/histograms/ip-versions")
    @Operation(operationId = "findL4SessionIpVersions", summary = "Get session count per IP version",
            description = "Returns the number of sessions and their total bytes for IPv4 and for IPv6, limited to "
                    + "the sessions matching the filters. Both versions are returned, IPv4 first, also when one "
                    + "has no sessions. The metadata of each version carries the value that an ip_version filter "
                    + "can be built from.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    public Response sessionIpVersions(@Parameter(hidden = true) @Context SecurityContext sc,
                                      @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                      @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                      @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        Map<Long, NumberNumberNumberAggregationResult> byVersion = Maps.newHashMap();
        for (NumberNumberNumberAggregationResult version : nzyme.getEthernet().l4()
                .getIpVersionHistogram(timeRange, filters, taps)) {
            byVersion.put(version.key(), version);
        }

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (int version : IP_VERSIONS) {
            NumberNumberNumberAggregationResult result = byVersion.get((long) version);
            String name = "IPv" + version;

            Map<String, Object> metadata = Maps.newHashMap();
            metadata.put("filter_value", version);

            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(name, HistogramValueType.GENERIC, metadata),
                    HistogramValueStructureResponse.create(result == null ? 0 : result.value1(), HistogramValueType.INTEGER, null),
                    HistogramValueStructureResponse.create(result == null ? 0 : result.value2(), HistogramValueType.BYTES, null),
                    name
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(values.size(), true, values)).build();
    }

    @GET
    @Path("/sessions/histograms/tags")
    @Operation(operationId = "findL4SessionTags", summary = "Get session count per tag",
            description = "Returns the tags Nzyme assigned to sessions, for example TLS or DNS, with the number of "
                    + "sessions and their total bytes per tag, limited to the sessions matching the filters. A "
                    + "session with several tags is counted for each of them and sessions without tags are not "
                    + "counted. Sorted by session count, most first, unless a sorting column is passed. Results "
                    + "are paginated.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown sorting column or direction.", content = @Content)
    public Response sessionTags(@Parameter(hidden = true) @Context SecurityContext sc,
                                @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                @Parameter(description = "Sorting column. One of KEY (tag), VALUE1 (sessions) or VALUE2 (bytes). Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        ThreeColumnWithKeyHistogramOrderColumn orderColumn = ThreeColumnWithKeyHistogramOrderColumn.VALUE1;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = ThreeColumnWithKeyHistogramOrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        AggregationPage<StringNumberNumberAggregationResult> page = nzyme.getEthernet().l4()
                .getSessionTags(timeRange, filters, RestHelpers.pageSize(limit), Math.max(offset, 0),
                        orderColumn, orderDirection, taps);

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (StringNumberNumberAggregationResult tag : page.results()) {
            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(tag.key(), HistogramValueType.GENERIC, null),
                    HistogramValueStructureResponse.create(tag.value1(), HistogramValueType.INTEGER, null),
                    HistogramValueStructureResponse.create(tag.value2(), HistogramValueType.BYTES, null),
                    tag.key()
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(page.total(), true, values)).build();
    }

    @GET
    @Path("/sessions/histograms/sources/fanout/top")
    @Operation(operationId = "findL4SourceFanOut", summary = "List source addresses by fan-out",
            description = "Returns source addresses with the number of distinct destination addresses and distinct "
                    + "destination ports they communicated with, limited to the sessions matching the filters. "
                    + "Sorted by distinct destination ports, most first, unless a sorting column is passed. "
                    + "Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response sourceFanOut(@Parameter(hidden = true) @Context SecurityContext sc,
                                 @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                 @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                 @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") String timeRangeParameter,
                                 @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                 @Parameter(description = "Sorting column. One of KEY, VALUE1 (distinct destination addresses) or VALUE2 (distinct destination ports). Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                 @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                 @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                 @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                 @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {

        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        ThreeColumnWithKeyHistogramOrderColumn orderColumn = ThreeColumnWithKeyHistogramOrderColumn.VALUE2;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = ThreeColumnWithKeyHistogramOrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        AggregationPage<L4AddressDataAddressNumberNumberAggregationResult> page = nzyme.getEthernet().l4()
                .getSourceFanOut(timeRange, filters, limit, offset, orderColumn, orderDirection, taps);

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (L4AddressDataAddressNumberNumberAggregationResult source : page.results()) {
            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(
                            RestHelpers.L4AddressDataToResponse(
                                    nzyme, organizationId, tenantId, L4Type.NONE, source.key()
                            ),
                            HistogramValueType.L4_ADDRESS_NO_PORT,
                            null
                    ),
                    HistogramValueStructureResponse.create(source.value1(), HistogramValueType.INTEGER, null),
                    HistogramValueStructureResponse.create(source.value2(), HistogramValueType.INTEGER, null),
                    source.key().address()
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(page.total(), true, values)).build();
    }

    @GET
    @Path("/sessions/histograms/sources/traffic/macs/top")
    @Operation(operationId = "findL4TopTrafficSourceMacs", summary = "List top traffic source MAC addresses",
            description = "Returns the MAC addresses that sent the most session traffic, with received and "
                    + "transmitted bytes. Busiest first. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response topTrafficSourceMacs(@Parameter(hidden = true) @Context SecurityContext sc,
                                         @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                         @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                         @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") String timeRangeParameter,
                                         @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                         @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                         @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                         @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {

        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        AggregationPage<StringNumberNumberAggregationResult> page = nzyme.getEthernet().l4()
                .getTopTrafficSourceMacs(timeRange, filters, limit, offset, taps);

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (StringNumberNumberAggregationResult source : page.results()) {
            Optional<MacAddressContextEntry> sourceContext = nzyme.getContextService().findMacAddressContext(
                    source.key(),
                    organizationId,
                    tenantId
            );

            Optional<AssetEntry> sourceAsset = nzyme.getAssetsManager()
                    .findAssetByMac(source.key(), organizationId, tenantId);

            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(source.key(),
                            HistogramValueType.ETHERNET_MAC,
                            EthernetMacAddressResponse.create(
                                    source.key(),
                                    nzyme.getOuiService().lookup(source.key()).orElse(null),
                                    sourceAsset.map(AssetEntry::uuid).orElse(null),
                                    sourceAsset.map(AssetEntry::isActive).orElse(null),
                                    macContextEntryToResponse(sourceContext)
                            )
                    ),
                    HistogramValueStructureResponse.create(source.value1(), HistogramValueType.BYTES, null),
                    HistogramValueStructureResponse.create(source.value2(), HistogramValueType.BYTES, null),
                    source.key()
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(page.total(), false, values)).build();
    }

    @GET
    @Path("/sessions/histograms/sources/traffic/addresses/top")
    @Operation(operationId = "findL4TopTrafficSourceAddresses", summary = "List top traffic source addresses",
            description = "Returns the IP addresses that sent the most session traffic, with received and "
                    + "transmitted bytes. Busiest first. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response topTrafficSourceAddresses(@Parameter(hidden = true) @Context SecurityContext sc,
                                              @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                              @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                              @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") String timeRangeParameter,
                                              @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                              @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                              @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                              @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {

        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        AggregationPage<L4AddressDataAddressNumberNumberAggregationResult> page = nzyme.getEthernet().l4()
                .getTopTrafficSourceAddresses(timeRange, filters, limit, offset, taps);

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (L4AddressDataAddressNumberNumberAggregationResult source : page.results()) {

            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(
                            RestHelpers.L4AddressDataToResponse(
                                    nzyme, organizationId, tenantId, L4Type.NONE, source.key()
                            ),
                            HistogramValueType.L4_ADDRESS,
                            null
                    ),
                    HistogramValueStructureResponse.create(source.value1(), HistogramValueType.BYTES, null),
                    HistogramValueStructureResponse.create(source.value2(), HistogramValueType.BYTES, null),
                    source.key().address()
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(page.total(), false, values)).build();
    }


    @GET
    @Path("/sessions/histograms/destinations/traffic/macs/top")
    @Operation(operationId = "findL4TopTrafficDestinationMacs", summary = "List top traffic destination MAC addresses",
            description = "Returns the MAC addresses that received the most session traffic, with received and "
                    + "transmitted bytes. Busiest first. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response topTrafficDestinationMacs(@Parameter(hidden = true) @Context SecurityContext sc,
                                              @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                              @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                              @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") String timeRangeParameter,
                                              @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                              @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                              @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                              @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {

        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        AggregationPage<StringNumberNumberAggregationResult> page = nzyme.getEthernet().l4()
                .getTopTrafficDestinationMacs(timeRange, filters, limit, offset, taps);

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (StringNumberNumberAggregationResult dest : page.results()) {
            Optional<MacAddressContextEntry> destinationContext = nzyme.getContextService().findMacAddressContext(
                    dest.key(),
                    organizationId,
                    tenantId
            );

            Optional<AssetEntry> destinationAsset = nzyme.getAssetsManager()
                    .findAssetByMac(dest.key(), organizationId, tenantId);

            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(dest.key(),
                            HistogramValueType.ETHERNET_MAC,
                            EthernetMacAddressResponse.create(
                                    dest.key(),
                                    nzyme.getOuiService().lookup(dest.key()).orElse(null),
                                    destinationAsset.map(AssetEntry::uuid).orElse(null),
                                    destinationAsset.map(AssetEntry::isActive).orElse(null),
                                    macContextEntryToResponse(destinationContext)
                            )
                    ),
                    HistogramValueStructureResponse.create(dest.value1(), HistogramValueType.BYTES, null),
                    HistogramValueStructureResponse.create(dest.value2(), HistogramValueType.BYTES, null),
                    dest.key()
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(page.total(), false, values)).build();
    }

    @GET
    @Path("/sessions/histograms/destinations/traffic/addresses/top")
    @Operation(operationId = "findL4TopTrafficDestinationAddresses", summary = "List top traffic destination addresses",
            description = "Returns the IP addresses that received the most session traffic, with received and "
                    + "transmitted bytes. Busiest first. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response topTrafficDestinationAddresses(@Parameter(hidden = true) @Context SecurityContext sc,
                                                   @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                                   @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                                   @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") String timeRangeParameter,
                                                   @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                                   @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                                   @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                                   @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {

        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        AggregationPage<L4AddressDataAddressNumberNumberAggregationResult> page = nzyme.getEthernet().l4()
                .getTopTrafficDestinationAddresses(timeRange, filters, limit, offset, taps);

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (L4AddressDataAddressNumberNumberAggregationResult dest : page.results()) {

            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(
                            RestHelpers.L4AddressDataToResponse(
                                    nzyme, organizationId, tenantId, L4Type.NONE, dest.key()
                            ),
                            HistogramValueType.L4_ADDRESS,
                            null
                    ),
                    HistogramValueStructureResponse.create(dest.value1(), HistogramValueType.BYTES, null),
                    HistogramValueStructureResponse.create(dest.value2(), HistogramValueType.BYTES, null),
                    dest.key().address()
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(page.total(), false, values)).build();
    }

    @GET
    @Path("/sessions/histograms/ports/destination/all/top")
    @Operation(operationId = "findL4TopDestinationPorts", summary = "List top destination ports",
            description = "Returns the destination ports with the most sessions, including the session count and "
                    + "the total bytes per port. Busiest first. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    public Response topDestinationPorts(@Parameter(hidden = true) @Context SecurityContext sc,
                                        @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") String timeRangeParameter,
                                        @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                        @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                        @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                        @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {

        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        AggregationPage<NumberNumberNumberAggregationResult> page = nzyme.getEthernet().l4()
                .getTopDestinationPorts(timeRange, filters, limit, offset, taps);

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (NumberNumberNumberAggregationResult port : page.results()) {
            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(port.key(), HistogramValueType.L4_PORT, null),
                    HistogramValueStructureResponse.create(port.value1(), HistogramValueType.INTEGER, null),
                    HistogramValueStructureResponse.create(port.value2(), HistogramValueType.BYTES, null),
                    String.valueOf(port.key())
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(page.total(), false, values)).build();
    }

    @GET
    @Path("/sessions/histograms/ports/destination/non-ephemeral/bottom")
    @Operation(operationId = "findL4LeastCommonDestinationPorts", summary = "List least common destination ports",
            description = "Returns the non-ephemeral destination ports with the fewest sessions, including the "
                    + "session count and the total bytes per port. Rarely used service ports often point at "
                    + "unexpected services on the network. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    public Response leastCommonNonEphemeralDestinationPorts(@Parameter(hidden = true) @Context SecurityContext sc,
                                                            @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") String timeRangeParameter,
                                                            @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                                            @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                                            @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                                            @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {

        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        AggregationPage<NumberNumberNumberAggregationResult> page = nzyme.getEthernet().l4()
                .getLeastCommonNonEphemeralDestinationPorts(timeRange, filters, limit, offset, taps);

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (NumberNumberNumberAggregationResult port : page.results()) {
            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(port.key(), HistogramValueType.L4_PORT, null),
                    HistogramValueStructureResponse.create(port.value1(), HistogramValueType.INTEGER, null),
                    HistogramValueStructureResponse.create(port.value2(), HistogramValueType.BYTES, null),
                    String.valueOf(port.key())
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(page.total(), false, values)).build();
    }

    private L4SessionDetailsResponse buildSessionDetailsResponse(UUID organizationId, UUID tenantId, L4Session session) {
        return L4SessionDetailsResponse.create(
                session.sessionKey(),
                L4AddressTypeResponse.valueOf(session.l4Type().toString()),
                RestHelpers.L4AddressDataToResponse(
                        nzyme, organizationId, tenantId, session.l4Type(), session.source()
                ),
                RestHelpers.L4AddressDataToResponse(
                        nzyme, organizationId, tenantId, session.l4Type(), session.destination()
                ),
                session.bytesRxCount() + session.bytesTxCount(),
                session.bytesRxCount(),
                session.bytesTxCount(),
                session.segmentsCount(),
                session.startTime(),
                session.endTime(),
                session.mostRecentSegmentTime(),
                session.durationMs(),
                session.state(),
                session.tags(),
                session.fingerprint(),
                TcpSignature.shortId(session.fingerprint())
        );
    }

}