package app.nzyme.core.rest.resources.ethernet;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.generic.StringNumberNumberAggregationResult;
import app.nzyme.core.database.generic.ThreeColumnWithKeyHistogramOrderColumn;
import app.nzyme.core.ethernet.InternalAddresses;
import app.nzyme.core.ethernet.L4Type;
import app.nzyme.core.ethernet.l4.db.L4AddressAttributes;
import app.nzyme.core.ethernet.l4.db.L4AddressData;
import app.nzyme.core.rest.responses.ethernet.L4AddressResponse;
import app.nzyme.core.ethernet.snmp.SNMP;
import app.nzyme.core.rest.RemoteSessionsResource;
import app.nzyme.core.rest.RestHelpers;
import app.nzyme.plugin.rest.security.RESTSecured;
import app.nzyme.core.rest.responses.ethernet.snmp.SNMPPairDetailsResponse;
import app.nzyme.core.rest.responses.ethernet.snmp.SNMPPairsListResponse;
import app.nzyme.core.rest.responses.shared.HistogramValueStructureResponse;
import app.nzyme.core.rest.responses.shared.HistogramValueType;
import app.nzyme.core.rest.responses.shared.NumericHistogramResponse;
import app.nzyme.core.rest.responses.shared.ThreeColumnTableHistogramResponse;
import app.nzyme.core.rest.responses.shared.ThreeColumnTableHistogramValueResponse;
import app.nzyme.core.shared.db.GenericIntegerHistogramEntry;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.plugin.rest.security.PermissionLevel;
import com.google.common.collect.Lists;
import com.google.common.net.InetAddresses;
import com.google.common.collect.Maps;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Nullable;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.joda.time.DateTime;

import java.net.InetAddress;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Path("/api/ethernet/snmp")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "SNMP", description = "SNMP communication that Nzyme taps observed on the network. SNMP has no sessions: "
        + "a manager asks an agent again and again. The unit here is a pair, one manager and one agent with the "
        + "version and the community or user name they use, together with counts of what was sent between them in "
        + "the time range. Of versions 1 and 2c only well-known default communities are stored by name. Every other "
        + "community is reported as Custom.")
public class SNMPResource extends RemoteSessionsResource {

    @Inject
    private NzymeNode nzyme;

    @GET
    @Path("/pairs")
    @Operation(operationId = "findSnmpPairs", summary = "List SNMP pairs",
            description = "Returns all pairs of a manager and an agent that exchanged SNMP messages in the time range, "
                    + "the one seen last first by default. All counts are those of the time range. Engine ID probes of "
                    + "version 3 are pairs of their own, marked by their type.")
    @ApiResponse(responseCode = "200", description = "Pairs found.",
            content = @Content(schema = @Schema(implementation = SNMPPairsListResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response pairs(@Parameter(hidden = true) @Context SecurityContext sc,
                          @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                          @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                          @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                          @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                          @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                          @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                          @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                          @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                          @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<Order<SNMP.OrderColumn>> order = order(
                SNMP.OrderColumn.class, SNMP.OrderColumn.LAST_SEEN, orderColumnParam, orderDirectionParam
        );
        if (order.isEmpty()) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        long total = nzyme.getEthernet().snmp().count(timeRange, filters, taps);

        InternalAddresses.Rules internal = nzyme.getEthernet().internalAddresses().of(organizationId, tenantId);

        List<SNMPPairDetailsResponse> pairs = Lists.newArrayList();
        for (SNMP.Pair pair : nzyme.getEthernet().snmp().find(timeRange, filters, order.get().column(),
                order.get().direction(), RestHelpers.pageSize(limit), Math.max(offset, 0), taps)) {
            pairs.add(buildPairDetails(pair, internal, organizationId, tenantId));
        }

        return Response.ok(SNMPPairsListResponse.create(total, pairs)).build();
    }

    @GET
    @Path("/pairs/show/{pair_key}")
    @Operation(operationId = "findSnmpPair", summary = "Get an SNMP pair",
            description = "Returns a single pair by its key, with the counts of the time range.")
    @ApiResponse(responseCode = "200", description = "Pair found.",
            content = @Content(schema = @Schema(implementation = SNMPPairDetailsResponse.class)))
    @ApiResponse(responseCode = "404", description = "Pair not found in the time range, or organization or tenant not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response pair(@Parameter(hidden = true) @Context SecurityContext sc,
                         @Parameter(description = "Key of the pair.") @PathParam("pair_key") String pairKey,
                         @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                         @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                         @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                         @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<SNMP.Pair> pair = nzyme.getEthernet().snmp().findOne(pairKey, timeRange, taps);
        if (pair.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        InternalAddresses.Rules internal = nzyme.getEthernet().internalAddresses().of(organizationId, tenantId);

        return Response.ok(buildPairDetails(pair.get(), internal, organizationId, tenantId)).build();
    }

    @GET
    @Path("/pairs/messages/histogram")
    @Operation(operationId = "findSnmpMessagesHistogram", summary = "Get histogram of SNMP messages",
            description = "Returns the number of SNMP messages in each bucket of the time range. "
                    + "The bucket size is chosen automatically based on the length of the time range.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = NumericHistogramResponse.class)))
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response messagesHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                      @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                      @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                      @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Bucketing.BucketingConfiguration bucketing = Bucketing.getConfig(timeRange);
        Filters filters = parseFilters(filtersParameter, sc);

        Map<DateTime, Integer> buckets = Maps.newHashMap();
        for (GenericIntegerHistogramEntry bucket : nzyme.getEthernet().snmp()
                .messagesHistogram(timeRange, bucketing, filters, taps)) {
            buckets.put(bucket.bucket(), bucket.value());
        }

        return Response.ok(NumericHistogramResponse.create(buckets, bucketing.bucketSizeMs())).build();
    }

    @GET
    @Path("/pairs/managers/top/histogram")
    @Operation(operationId = "findSnmpTopManagers", summary = "List top SNMP managers",
            description = "Returns the managers that talk with the most agents in the time range, together with the number of "
                    + "agents and the number of messages.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topManagersHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                         @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                         @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                         @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                         @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                         @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                         @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                         @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                         @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                         @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        return topAddresses(SNMP.Side.MANAGER, sc, organizationId, tenantId, timeRangeParameter, filtersParameter,
                tapIds, orderColumnParam, orderDirectionParam, limit, offset);
    }

    @GET
    @Path("/pairs/agents/top/histogram")
    @Operation(operationId = "findSnmpTopAgents", summary = "List top SNMP agents",
            description = "Returns the agents that talk with the most managers in the time range, together with the number of "
                    + "managers and the number of messages.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topAgentsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                       @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                       @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                       @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                       @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                       @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                       @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                       @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                       @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                       @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        return topAddresses(SNMP.Side.AGENT, sc, organizationId, tenantId, timeRangeParameter, filtersParameter,
                tapIds, orderColumnParam, orderDirectionParam, limit, offset);
    }

    @GET
    @Path("/pairs/versions/top/histogram")
    @Operation(operationId = "findSnmpTopVersions", summary = "List top SNMP versions",
            description = "Returns the SNMP versions used by the most pairs in the time range, together with the number of pairs "
                    + "and the number of messages.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topVersionsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                         @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                         @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                         @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                         @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                         @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                         @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                         @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                         @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                         @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        return topValues(SNMP.Value.VERSION, sc, organizationId, tenantId, timeRangeParameter, filtersParameter,
                tapIds, orderColumnParam, orderDirectionParam, limit, offset);
    }

    @GET
    @Path("/pairs/communities/top/histogram")
    @Operation(operationId = "findSnmpTopCommunities", summary = "List top SNMP communities",
            description = "Returns the communities used by the most pairs in the time range, together with the number of pairs "
                    + "and the number of messages. Communities that are no well-known default are one value, Custom.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topCommunitiesHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                            @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                            @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                            @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                            @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                            @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                            @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                            @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        return topValues(SNMP.Value.COMMUNITY, sc, organizationId, tenantId, timeRangeParameter, filtersParameter,
                tapIds, orderColumnParam, orderDirectionParam, limit, offset);
    }

    @GET
    @Path("/pairs/usernames/top/histogram")
    @Operation(operationId = "findSnmpTopUserNames", summary = "List top SNMP user names",
            description = "Returns the user names of SNMP version 3 used by the most pairs in the time range, together with the "
                    + "number of pairs and the number of messages.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topUserNamesHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                          @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                          @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                          @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                          @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                          @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                          @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                          @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                          @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                          @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        return topValues(SNMP.Value.USER_NAME, sc, organizationId, tenantId, timeRangeParameter, filtersParameter,
                tapIds, orderColumnParam, orderDirectionParam, limit, offset);
    }

    @GET
    @Path("/pairs/securitylevels/top/histogram")
    @Operation(operationId = "findSnmpTopSecurityLevels", summary = "List top SNMP security levels",
            description = "Returns the security levels of SNMP version 3 used by the most pairs in the time range, together with "
                    + "the number of pairs and the number of messages.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topSecurityLevelsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                               @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                               @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                               @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                               @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                               @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                               @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                               @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                               @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                               @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        return topValues(SNMP.Value.SECURITY_LEVEL, sc, organizationId, tenantId, timeRangeParameter, filtersParameter,
                tapIds, orderColumnParam, orderDirectionParam, limit, offset);
    }

    private Response topAddresses(SNMP.Side side,
                                  SecurityContext sc,
                                  UUID organizationId,
                                  UUID tenantId,
                                  String timeRangeParameter,
                                  String filtersParameter,
                                  String tapIds,
                                  @Nullable String orderColumnParam,
                                  @Nullable String orderDirectionParam,
                                  int limit,
                                  int offset) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<Order<ThreeColumnWithKeyHistogramOrderColumn>> order = order(
                ThreeColumnWithKeyHistogramOrderColumn.class, ThreeColumnWithKeyHistogramOrderColumn.VALUE1,
                orderColumnParam, orderDirectionParam
        );
        if (order.isEmpty()) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        long count = nzyme.getEthernet().snmp().countAddresses(side, timeRange, filters, taps);
        InternalAddresses.Rules internal = nzyme.getEthernet().internalAddresses().of(organizationId, tenantId);

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (SNMP.AddressCount x : nzyme.getEthernet().snmp().topAddresses(side, timeRange, filters,
                RestHelpers.pageSize(limit), Math.max(offset, 0), order.get().column(), order.get().direction(), taps)) {
            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(
                            endpoint(x.mac(), x.address(), internal, organizationId, tenantId),
                            HistogramValueType.L4_ADDRESS_NO_PORT,
                            null),
                    HistogramValueStructureResponse.create(x.value1(), HistogramValueType.INTEGER, null),
                    HistogramValueStructureResponse.create(x.value2(), HistogramValueType.INTEGER, null),
                    x.address()
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(count, true, values)).build();
    }

    private Response topValues(SNMP.Value value,
                               SecurityContext sc,
                               UUID organizationId,
                               UUID tenantId,
                               String timeRangeParameter,
                               String filtersParameter,
                               String tapIds,
                               @Nullable String orderColumnParam,
                               @Nullable String orderDirectionParam,
                               int limit,
                               int offset) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<Order<ThreeColumnWithKeyHistogramOrderColumn>> order = order(
                ThreeColumnWithKeyHistogramOrderColumn.class, ThreeColumnWithKeyHistogramOrderColumn.VALUE1,
                orderColumnParam, orderDirectionParam
        );
        if (order.isEmpty()) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        long count = nzyme.getEthernet().snmp().countValues(value, timeRange, filters, taps);

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (StringNumberNumberAggregationResult x : nzyme.getEthernet().snmp().topValues(value, timeRange, filters,
                RestHelpers.pageSize(limit), Math.max(offset, 0), order.get().column(), order.get().direction(), taps)) {
            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(x.key(), HistogramValueType.GENERIC, null),
                    HistogramValueStructureResponse.create(x.value1(), HistogramValueType.INTEGER, null),
                    HistogramValueStructureResponse.create(x.value2(), HistogramValueType.INTEGER, null),
                    x.key()
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(count, true, values)).build();
    }

    // The table holds no address details. What is internal follows the rules of the tenant as they are now.
    private L4AddressResponse endpoint(@Nullable String mac,
                                       String address,
                                       InternalAddresses.Rules internal,
                                       UUID organizationId,
                                       UUID tenantId) {
        InetAddress inet = InetAddresses.forString(address);
        L4AddressAttributes attributes = L4AddressAttributes.create(
                internal.isSiteLocal(inet), inet.isLoopbackAddress(), inet.isMulticastAddress()
        );

        return address(nzyme, organizationId, tenantId, L4Type.UDP,
                L4AddressData.create(mac, address, null, null, attributes));
    }

    private SNMPPairDetailsResponse buildPairDetails(SNMP.Pair p,
                                                     InternalAddresses.Rules internal,
                                                     UUID organizationId,
                                                     UUID tenantId) {
        return SNMPPairDetailsResponse.create(
                p.pairKey(),
                endpoint(p.managerMac(), p.managerAddress(), internal, organizationId, tenantId),
                endpoint(p.agentMac(), p.agentAddress(), internal, organizationId, tenantId),
                p.type(),
                p.version(),
                p.communityType(),
                p.community(),
                p.userName(),
                p.securityLevel(),
                p.engineId(),
                p.systemName(),
                p.systemDescription(),
                p.readRequests(),
                p.writeRequests(),
                p.responses(),
                p.errorResponses(),
                p.notifications(),
                p.messages(),
                p.bytesCount(),
                p.firstSeen(),
                p.lastSeen()
        );
    }

}
