package app.nzyme.core.rest.resources.ethernet;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.db.AssetEntry;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.TooMuchDataException;
import app.nzyme.core.database.generic.AggregationPage;
import app.nzyme.core.database.generic.ThreeColumnHistogramOrderColumn;
import app.nzyme.core.database.generic.ThreeColumnWithKeyHistogramOrderColumn;
import app.nzyme.core.ethernet.ndp.NDP;
import app.nzyme.core.ethernet.ndp.NdpPrefix;
import app.nzyme.core.ethernet.ndp.NdpRoute;
import app.nzyme.core.rest.RestHelpers;
import app.nzyme.core.rest.TapDataHandlingResource;
import app.nzyme.core.rest.responses.ethernet.EthernetMacAddressResponse;
import app.nzyme.core.rest.responses.ethernet.ndp.NdpMessageResponse;
import app.nzyme.core.rest.responses.ethernet.ndp.NdpMessagesListResponse;
import app.nzyme.core.rest.responses.ethernet.ndp.NdpRouterAdvertisementResponse;
import app.nzyme.core.rest.responses.ethernet.ndp.NdpRouterAdvertisementsListResponse;
import app.nzyme.core.rest.responses.ethernet.ndp.NdpStatisticsBucketResponse;
import app.nzyme.core.rest.responses.shared.HistogramValueStructureResponse;
import app.nzyme.core.rest.responses.shared.HistogramValueType;
import app.nzyme.core.rest.responses.shared.ThreeColumnTableHistogramResponse;
import app.nzyme.core.rest.responses.shared.ThreeColumnTableHistogramValueResponse;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.plugin.rest.security.PermissionLevel;
import app.nzyme.plugin.rest.security.RESTSecured;
import com.google.common.collect.Lists;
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
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.joda.time.DateTime;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;


@Path("/api/ethernet/ndp")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "NDP", description = "IPv6 neighbor discovery that taps recorded on the Ethernet network: neighbor and "
        + "router solicitations, neighbor advertisements and router advertisements. It is what ARP is for IPv4. "
        + "Identical messages are counted together per report of a tap.")
public class NdpResource extends TapDataHandlingResource {

    private static final ObjectMapper OM = new ObjectMapper();

    private static final List<String> NEIGHBOR_MESSAGE_TYPES = List.of(
            NDP.NEIGHBOR_SOLICITATION, NDP.NEIGHBOR_ADVERTISEMENT
    );

    @Inject
    private NzymeNode nzyme;

    @GET
    @Path("/messages")
    @Operation(operationId = "findNdpMessages", summary = "List NDP solicitations and neighbor advertisements",
            description = "Returns neighbor solicitations, neighbor advertisements and router solicitations in the "
                    + "time range, most recently seen first by default. Identical messages that a tap recorded "
                    + "within one report are one entry with a packet count. The source and target addresses are "
                    + "enriched with asset, OUI and context information. A hop limit other than 255 means the "
                    + "message was not sent from the local link. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Messages found.",
            content = @Content(schema = @Schema(implementation = NdpMessagesListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown sorting column or direction.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response messages(@Parameter(hidden = true) @Context SecurityContext sc,
                             @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                             @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                             @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                             @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                             @Parameter(description = "Sorting column. Defaults to the time a message was last seen.") @QueryParam("order_column") @Nullable String orderColumnParam,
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

        NDP.MessageOrderColumn orderColumn = NDP.MessageOrderColumn.LAST_SEEN;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = NDP.MessageOrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        NDP ndp = nzyme.getEthernet().ndp();
        long total = ndp.countAllMessages(timeRange, filters, taps);

        List<NdpMessageResponse> messages = Lists.newArrayList();
        for (NDP.Message m : ndp.findAllMessages(timeRange, filters, RestHelpers.pageSize(limit), Math.max(offset, 0), orderColumn, orderDirection, taps)) {
            // An advertisement names the MAC address of its target itself.
            String targetMac = m.targetLinkLayerAddress() != null ? m.targetLinkLayerAddress()
                    : NDP.NEIGHBOR_ADVERTISEMENT.equals(m.messageType()) ? m.sourceMac() : null;

            messages.add(NdpMessageResponse.create(
                    m.tapUuid(),
                    m.messageType(),
                    RestHelpers.internalAddressDataToResponse(nzyme, m.sourceMac(), m.sourceAddress(), organizationId, tenantId),
                    m.destinationAddress(),
                    m.destinationMac(),
                    m.hopLimit(),
                    RestHelpers.internalAddressDataToResponse(nzyme, targetMac, m.targetAddress(), organizationId, tenantId),
                    m.sourceLinkLayerAddress(),
                    m.targetLinkLayerAddress(),
                    m.router(),
                    m.solicited(),
                    m.overrides(),
                    m.packetCount(),
                    m.firstSeen(),
                    m.lastSeen()
            ));
        }

        return Response.ok(NdpMessagesListResponse.create(total, messages)).build();
    }

    @GET
    @Path("/messages/statistics")
    @Operation(operationId = "findNdpStatistics", summary = "Get NDP message statistics",
            description = "Returns packet counts per time bucket for neighbor solicitations, neighbor advertisements "
                    + "and router solicitations, limited to the messages matching the filters. The response is an "
                    + "object that maps each bucket timestamp to its values. The bucket size is chosen automatically "
                    + "from the time range.")
    @ApiResponse(responseCode = "200", description = "Statistics found.",
            content = @Content(schema = @Schema(implementation = Object.class)))
    public Response statistics(@Parameter(hidden = true) @Context SecurityContext sc,
                               @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                               @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                               @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Bucketing.BucketingConfiguration bucketing = Bucketing.getConfig(timeRange);
        Filters filters = parseFilters(filtersParameter, sc);

        Map<DateTime, NdpStatisticsBucketResponse> statistics = Maps.newHashMap();
        for (NDP.StatisticsBucket s : nzyme.getEthernet().ndp().getStatistics(timeRange, bucketing, filters, taps)) {
            statistics.put(s.bucket(), NdpStatisticsBucketResponse.create(
                    s.neighborSolicitations(), s.neighborAdvertisements(), s.routerSolicitations()
            ));
        }

        return Response.ok(statistics).build();
    }

    @GET
    @Path("/messages/histograms/sources")
    @Operation(operationId = "findNdpMessageSources", summary = "List sources of neighbor solicitations or advertisements",
            description = "Returns the MAC addresses of the senders of neighbor solicitations or neighbor "
                    + "advertisements, with the number of different target addresses and the number of packets, "
                    + "limited to the messages matching the filters. The MAC address is the link-layer address a "
                    + "message names for its sender, or the one it was sent from if it names none. A source that "
                    + "solicits many addresses sweeps the link. A source that advertises many addresses answers "
                    + "for them. Sources with the most target addresses come first by default. Packets of several "
                    + "taps add up. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown message type, sorting column or direction.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The time range holds more data than can be summarized within 30 seconds. Select a shorter time range or fewer taps.", content = @Content)
    public Response messageSources(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                   @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                   @Parameter(description = "Which messages to count: NEIGHBOR_SOLICITATION or NEIGHBOR_ADVERTISEMENT.") @QueryParam("message_type") String messageType,
                                   @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                   @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                   @Parameter(description = "Sorting column: KEY (MAC address), VALUE1 (target addresses) or VALUE2 (packets). Defaults to VALUE1. Ignored without a sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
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

        if (messageType == null || !NEIGHBOR_MESSAGE_TYPES.contains(messageType)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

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

        AggregationPage<NDP.SourceTargets> sources;
        try {
            sources = nzyme.getEthernet().ndp().getMessageSources(
                    messageType, timeRange, filters, RestHelpers.pageSize(limit), Math.max(offset, 0), orderColumn,
                    orderDirection, taps
            );
        } catch (TooMuchDataException e) {
            return Response.status(422).build();
        }

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (NDP.SourceTargets source : sources.results()) {
            values.add(ThreeColumnTableHistogramValueResponse.create(
                    macValue(source.mac(), organizationId, tenantId),
                    HistogramValueStructureResponse.create(source.targets(), HistogramValueType.INTEGER, null),
                    HistogramValueStructureResponse.create(source.packets(), HistogramValueType.INTEGER, null),
                    source.mac()
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(sources.total(), true, values)).build();
    }

    @GET
    @Path("/messages/histograms/pairs")
    @Operation(operationId = "findNdpMessagePairs", summary = "List source and target pairs of neighbor solicitations or advertisements",
            description = "Returns pairs of sender MAC address and target address of neighbor solicitations or "
                    + "neighbor advertisements with their number of packets, limited to the messages matching the "
                    + "filters. The MAC address is the link-layer address a message names for its sender, or the "
                    + "one it was sent from if it names none. The target of a solicitation is the address that was "
                    + "asked for. The target of an advertisement is the address the sender answers for. Pairs with "
                    + "the most packets come first by default. Packets of several taps add up. Results are "
                    + "paginated.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown message type, sorting column or direction.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The time range holds more data than can be summarized within 30 seconds. Select a shorter time range or fewer taps.", content = @Content)
    public Response messagePairs(@Parameter(hidden = true) @Context SecurityContext sc,
                                 @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                 @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                 @Parameter(description = "Which messages to count: NEIGHBOR_SOLICITATION or NEIGHBOR_ADVERTISEMENT.") @QueryParam("message_type") String messageType,
                                 @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                 @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                 @Parameter(description = "Sorting column: VALUE1 (MAC address), VALUE2 (target address) or VALUE3 (packets). Defaults to VALUE3. Ignored without a sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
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

        if (messageType == null || !NEIGHBOR_MESSAGE_TYPES.contains(messageType)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        ThreeColumnHistogramOrderColumn orderColumn = ThreeColumnHistogramOrderColumn.VALUE3;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = ThreeColumnHistogramOrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        AggregationPage<NDP.AddressPair> pairs;
        try {
            pairs = nzyme.getEthernet().ndp().getMessagePairs(
                    messageType, timeRange, filters, RestHelpers.pageSize(limit), Math.max(offset, 0), orderColumn,
                    orderDirection, taps
            );
        } catch (TooMuchDataException e) {
            return Response.status(422).build();
        }

        return Response.ok(pairsResponse(pairs, organizationId, tenantId)).build();
    }

    @GET
    @Path("/router-advertisements")
    @Operation(operationId = "findNdpRouterAdvertisements", summary = "List NDP router advertisements",
            description = "Returns router advertisements in the time range, most recently seen first by default, "
                    + "with the prefixes, routes and DNS servers they announce. Identical advertisements that a tap "
                    + "recorded within one report are one entry with a packet count. Each list of an advertisement "
                    + "holds at most 32 entries. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Router advertisements found.",
            content = @Content(schema = @Schema(implementation = NdpRouterAdvertisementsListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown sorting column or direction.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response routerAdvertisements(@Parameter(hidden = true) @Context SecurityContext sc,
                                         @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                         @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                         @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                         @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                         @Parameter(description = "Sorting column. Defaults to the time an advertisement was last seen.") @QueryParam("order_column") @Nullable String orderColumnParam,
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

        NDP.RouterAdvertisementOrderColumn orderColumn = NDP.RouterAdvertisementOrderColumn.LAST_SEEN;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = NDP.RouterAdvertisementOrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        NDP ndp = nzyme.getEthernet().ndp();
        long total = ndp.countAllRouterAdvertisements(timeRange, filters, taps);

        List<NdpRouterAdvertisementResponse> advertisements = Lists.newArrayList();
        for (NDP.RouterAdvertisement ra : ndp
                .findAllRouterAdvertisements(timeRange, filters, RestHelpers.pageSize(limit), Math.max(offset, 0), orderColumn, orderDirection, taps)) {
            String routerMac = ra.sourceLinkLayerAddress() != null ? ra.sourceLinkLayerAddress() : ra.sourceMac();

            advertisements.add(NdpRouterAdvertisementResponse.create(
                    ra.tapUuid(),
                    RestHelpers.internalAddressDataToResponse(nzyme, routerMac, ra.sourceAddress(), organizationId, tenantId),
                    ra.sourceMac(),
                    ra.destinationAddress(),
                    ra.hopLimit(),
                    ra.sourceLinkLayerAddress(),
                    ra.currentHopLimit(),
                    ra.managed(),
                    ra.otherConfiguration(),
                    ra.preference(),
                    ra.routerLifetime(),
                    ra.reachableTime(),
                    ra.retransmitTimer(),
                    ra.mtu(),
                    list(ra.prefixes(), new TypeReference<List<NdpPrefix>>() { }),
                    list(ra.routes(), new TypeReference<List<NdpRoute>>() { }),
                    list(ra.dnsServers(), new TypeReference<List<String>>() { }),
                    ra.dnsServersLifetime(),
                    list(ra.dnsSearchList(), new TypeReference<List<String>>() { }),
                    ra.packetCount(),
                    ra.firstSeen(),
                    ra.lastSeen()
            ));
        }

        return Response.ok(NdpRouterAdvertisementsListResponse.create(total, advertisements)).build();
    }

    @GET
    @Path("/router-advertisements/histograms/routers")
    @Operation(operationId = "findNdpRouters", summary = "List routers by router advertisements",
            description = "Returns pairs of router MAC address and router address with their number of router "
                    + "advertisements, limited to the advertisements matching the filters. The MAC address is the "
                    + "link-layer address an advertisement names, or the one it was sent from if it names none. "
                    + "Advertisements that were sent from another MAC address than the one they name are a pair "
                    + "of their own, with that MAC address as other_sender in the metadata of the third column. "
                    + "Routers with the most advertisements come first by default. Advertisements of several taps "
                    + "add up. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown sorting column or direction.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The time range holds more data than can be summarized within 30 seconds. Select a shorter time range or fewer taps.", content = @Content)
    public Response routers(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                            @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                            @Parameter(description = "Sorting column: VALUE1 (MAC address), VALUE2 (router address) or VALUE3 (advertisements). Defaults to VALUE3. Ignored without a sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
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

        ThreeColumnHistogramOrderColumn orderColumn = ThreeColumnHistogramOrderColumn.VALUE3;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = ThreeColumnHistogramOrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        AggregationPage<NDP.Router> routers;
        try {
            routers = nzyme.getEthernet().ndp().getRouters(
                    timeRange, filters, RestHelpers.pageSize(limit), Math.max(offset, 0), orderColumn, orderDirection, taps
            );
        } catch (TooMuchDataException e) {
            return Response.status(422).build();
        }

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (NDP.Router router : routers.results()) {
            values.add(ThreeColumnTableHistogramValueResponse.create(
                    macValue(router.mac(), organizationId, tenantId),
                    addressValue(router.address(), organizationId, tenantId),
                    HistogramValueStructureResponse.create(
                            router.packets(),
                            HistogramValueType.INTEGER,
                            router.otherSender() == null ? null : Map.of("other_sender", router.otherSender())
                    ),
                    router.mac() + " -> " + router.address()
                            + (router.otherSender() == null ? "" : " (" + router.otherSender() + ")")
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(routers.total(), true, values)).build();
    }

    @GET
    @Path("/router-advertisements/histograms/announcements")
    @Operation(operationId = "findNdpAnnouncements", summary = "List what router advertisements announce",
            description = "Returns the prefixes, routes or DNS servers that router advertisements announced, with "
                    + "the number of different routers that announced each and the number of advertisements, "
                    + "limited to the advertisements matching the filters. Prefixes and routes are returned with "
                    + "their length. A router is counted by the MAC address its advertisement names, and once "
                    + "more for every other MAC address its advertisements were sent from. Values with "
                    + "the most advertisements come first by default. Advertisements of several taps add up. "
                    + "Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown type, sorting column or direction.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The time range holds more data than can be summarized within 30 seconds. Select a shorter time range or fewer taps.", content = @Content)
    public Response announcements(@Parameter(hidden = true) @Context SecurityContext sc,
                                  @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                  @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                  @Parameter(description = "What to list: PREFIXES, ROUTES or DNS_SERVERS.") @QueryParam("type") String typeParam,
                                  @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                  @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                  @Parameter(description = "Sorting column: KEY (announced value), VALUE1 (routers) or VALUE2 (advertisements). Defaults to VALUE2. Ignored without a sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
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

        NDP.Announcement announcement;
        try {
            announcement = NDP.Announcement.valueOf(String.valueOf(typeParam).toUpperCase());
        } catch (IllegalArgumentException e) {
            return Response.status(Response.Status.BAD_REQUEST).build();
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

        AggregationPage<NDP.AnnouncedValue> announced;
        try {
            announced = nzyme.getEthernet().ndp().getAnnouncedValues(
                    announcement, timeRange, filters, RestHelpers.pageSize(limit), Math.max(offset, 0), orderColumn,
                    orderDirection, taps
            );
        } catch (TooMuchDataException e) {
            return Response.status(422).build();
        }

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (NDP.AnnouncedValue value : announced.results()) {
            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(value.value(), HistogramValueType.MACHINE_DATA, null),
                    HistogramValueStructureResponse.create(value.routers(), HistogramValueType.INTEGER, null),
                    HistogramValueStructureResponse.create(value.packets(), HistogramValueType.INTEGER, null),
                    value.value()
            ));
        }

        return Response.ok(ThreeColumnTableHistogramResponse.create(announced.total(), true, values)).build();
    }

    private ThreeColumnTableHistogramResponse pairsResponse(AggregationPage<NDP.AddressPair> pairs,
                                                            UUID organizationId,
                                                            UUID tenantId) {
        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (NDP.AddressPair pair : pairs.results()) {
            values.add(ThreeColumnTableHistogramValueResponse.create(
                    macValue(pair.mac(), organizationId, tenantId),
                    addressValue(pair.address(), organizationId, tenantId),
                    HistogramValueStructureResponse.create(pair.packets(), HistogramValueType.INTEGER, null),
                    pair.mac() + " -> " + pair.address()
            ));
        }

        return ThreeColumnTableHistogramResponse.create(pairs.total(), true, values);
    }

    private HistogramValueStructureResponse addressValue(String address, UUID organizationId, UUID tenantId) {
        return HistogramValueStructureResponse.create(
                RestHelpers.internalAddressDataToResponse(nzyme, null, address, organizationId, tenantId),
                HistogramValueType.INTERNAL_ADDRESS,
                null
        );
    }

    private HistogramValueStructureResponse macValue(String mac, UUID organizationId, UUID tenantId) {
        Optional<AssetEntry> asset = nzyme.getAssetsManager().findAssetByMac(mac, organizationId, tenantId);

        return HistogramValueStructureResponse.create(
                mac,
                HistogramValueType.ETHERNET_MAC,
                EthernetMacAddressResponse.create(
                        mac,
                        nzyme.getOuiService().lookup(mac).orElse(null),
                        asset.map(AssetEntry::uuid).orElse(null),
                        asset.map(AssetEntry::isActive).orElse(null),
                        RestHelpers.macContextEntryToResponse(
                                nzyme.getContextService().findMacAddressContext(mac, organizationId, tenantId)
                        )
                )
        );
    }

    private static <T> List<T> list(@Nullable String json, TypeReference<List<T>> type) {
        if (json == null) {
            return List.of();
        }

        try {
            return OM.readValue(json, type);
        } catch (JacksonException e) {
            return List.of();
        }
    }

}
