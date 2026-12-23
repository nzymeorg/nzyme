package app.nzyme.core.rest.resources.ethernet;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.ethernet.rdp.RDP;
import app.nzyme.core.ethernet.rdp.db.RDPSessionEntry;
import app.nzyme.core.ethernet.rdp.db.RDPUdpTransportEntry;
import app.nzyme.core.ethernet.remote.RemoteSessionQueries;
import app.nzyme.core.rest.RemoteSessionsResource;
import app.nzyme.core.rest.RestHelpers;
import app.nzyme.core.rest.responses.ethernet.rdp.RDPSessionDetailsResponse;
import app.nzyme.core.rest.responses.ethernet.rdp.RDPSessionsListResponse;
import app.nzyme.core.rest.responses.ethernet.rdp.RDPUdpTransportResponse;
import app.nzyme.core.rest.responses.ethernet.rdp.RDPUdpTransportsListResponse;
import app.nzyme.core.rest.responses.shared.NumericHistogramResponse;
import app.nzyme.core.rest.responses.shared.ThreeColumnTableHistogramResponse;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.plugin.rest.security.PermissionLevel;
import app.nzyme.plugin.rest.security.RESTSecured;
import com.google.common.collect.Lists;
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

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Path("/api/ethernet/rdp")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "RDP", description = "RDP sessions that Nzyme taps observed on the network, read from the "
        + "connection request and its answer: the cookie or routing token of the client, the security protocols it "
        + "requested and the one the server selected or the reason it refused. Clients that use Standard RDP "
        + "Security also reveal their name, build and desktop size. Each session is keyed by its underlying TCP "
        + "session. Transports a client opened over UDP for a session are recognized by their handshake and "
        + "listed with the session.")
public class RDPResource extends RemoteSessionsResource {

    @Inject
    private NzymeNode nzyme;

    @GET
    @Path("/sessions")
    @Operation(operationId = "findRdpSessions", summary = "List RDP sessions",
            description = "Returns all RDP sessions observed in the time range, newest established first by default. "
                    + "Each session carries what was read from its negotiation and the number of bytes transferred, "
                    + "over its TCP connection and its UDP transports together.")
    @ApiResponse(responseCode = "200", description = "Sessions found.",
            content = @Content(schema = @Schema(implementation = RDPSessionsListResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response sessions(@Parameter(hidden = true) @Context SecurityContext sc,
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

        Optional<Order<RDP.OrderColumn>> order = order(
                RDP.OrderColumn.class, RDP.OrderColumn.ESTABLISHED_AT, orderColumnParam, orderDirectionParam
        );
        if (order.isEmpty()) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        long total = sessions().count(timeRange, filters, taps);

        List<RDPSessionDetailsResponse> sessions = Lists.newArrayList();
        for (RDPSessionEntry session : sessions().find(RDPSessionEntry.class, timeRange, filters,
                order.get().column().getExpression(), order.get().direction(), RestHelpers.pageSize(limit),
                Math.max(offset, 0), taps)) {
            sessions.add(buildSessionDetails(session, organizationId, tenantId));
        }

        return Response.ok(RDPSessionsListResponse.create(total, sessions)).build();
    }

    @GET
    @Path("/sessions/show/{session_key}")
    @Operation(operationId = "findRdpSession", summary = "Get an RDP session",
            description = "Returns a single RDP session by the session key of the underlying TCP session.")
    @ApiResponse(responseCode = "200", description = "Session found.",
            content = @Content(schema = @Schema(implementation = RDPSessionDetailsResponse.class)))
    @ApiResponse(responseCode = "404", description = "Session not found, or organization or tenant not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response session(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Session key of the underlying TCP session.") @PathParam("session_key") String sessionKey,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<RDPSessionEntry> session = sessions().findOne(RDPSessionEntry.class, sessionKey, taps);
        if (session.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(buildSessionDetails(session.get(), organizationId, tenantId)).build();
    }

    @GET
    @Path("/sessions/show/{session_key}/udptransports")
    @Operation(operationId = "findRdpSessionUdpTransports", summary = "List the UDP transports of an RDP session",
            description = "Returns the transports the client opened over UDP for the session, newest first. A "
                    + "transport belongs to the session a tap recorded for the same client and server with the same "
                    + "correlation identifier, or, for clients that send none, to the session that was in use "
                    + "when the transport started.")
    @ApiResponse(responseCode = "200", description = "Transports found.",
            content = @Content(schema = @Schema(implementation = RDPUdpTransportsListResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response sessionUdpTransports(@Parameter(hidden = true) @Context SecurityContext sc,
                                         @Parameter(description = "Session key of the underlying TCP session.") @PathParam("session_key") String sessionKey,
                                         @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                         @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                         @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                         @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                         @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        long total = nzyme.getEthernet().rdp().countUdpTransportsOfSession(sessionKey, taps);

        List<RDPUdpTransportResponse> transports = Lists.newArrayList();
        for (RDPUdpTransportEntry transport : nzyme.getEthernet().rdp().findUdpTransportsOfSession(
                sessionKey, RestHelpers.pageSize(limit), Math.max(offset, 0), taps)) {
            transports.add(buildUdpTransport(transport));
        }

        return Response.ok(RDPUdpTransportsListResponse.create(total, transports)).build();
    }

    @GET
    @Path("/udptransports/conversation/{session_key}")
    @Operation(operationId = "findRdpUdpTransportOfConversation", summary = "Get the RDP transport of a UDP conversation",
            description = "Returns the RDP transport that ran on a UDP conversation, by the session key of the "
                    + "conversation. A transport spans several conversations when it pauses, and each of them "
                    + "leads to it.")
    @ApiResponse(responseCode = "200", description = "Transport found.",
            content = @Content(schema = @Schema(implementation = RDPUdpTransportResponse.class)))
    @ApiResponse(responseCode = "404", description = "No transport on this conversation, or organization or tenant not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response udpTransportOfConversation(@Parameter(hidden = true) @Context SecurityContext sc,
                                               @Parameter(description = "Session key of the UDP conversation.") @PathParam("session_key") String sessionKey,
                                               @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                               @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                               @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<RDPUdpTransportEntry> transport = nzyme.getEthernet().rdp()
                .findUdpTransportOfConversation(sessionKey, taps);
        if (transport.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(buildUdpTransport(transport.get())).build();
    }

    @GET
    @Path("/sessions/active/histogram")
    @Operation(operationId = "findRdpActiveSessionsHistogram", summary = "Get histogram of active RDP sessions",
            description = "Returns the number of RDP sessions that were active in each bucket of the time range. "
                    + "The bucket size is chosen automatically based on the length of the time range.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = NumericHistogramResponse.class)))
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response activeSessionsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                            @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                            @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                            @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        return activeSessionsHistogram(nzyme, sessions(), sc, timeRangeParameter, filtersParameter, tapIds);
    }

    @GET
    @Path("/sessions/clients/top/histogram")
    @Operation(operationId = "findRdpTopClients", summary = "List top RDP clients",
            description = "Returns the client addresses with the most RDP sessions in the time range, together with "
                    + "the session count and the number of bytes.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topClientsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                        @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                        @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                        @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                        @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                        @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds,
                                        @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                        @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                        @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                        @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return topAddresses(nzyme, sessions(), RemoteSessionQueries.Side.CLIENT,
                sc, organizationId, tenantId, timeRangeParameter, filtersParameter, tapIds, orderColumnParam,
                orderDirectionParam, limit, offset);
    }

    @GET
    @Path("/sessions/servers/top/histogram")
    @Operation(operationId = "findRdpTopServers", summary = "List top RDP servers",
            description = "Returns the server addresses with the most RDP sessions in the time range, together with "
                    + "the session count and the number of bytes.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topServersHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                        @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                        @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                        @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                        @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                        @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds,
                                        @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                        @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                        @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                        @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return topAddresses(nzyme, sessions(), RemoteSessionQueries.Side.SERVER,
                sc, organizationId, tenantId, timeRangeParameter, filtersParameter, tapIds, orderColumnParam,
                orderDirectionParam, limit, offset);
    }

    @GET
    @Path("/sessions/securityprotocols/top/histogram")
    @Operation(operationId = "findRdpTopSecurityProtocols", summary = "List top RDP security protocols",
            description = "Returns the security protocols that servers selected in the most RDP sessions in the time "
                    + "range, together with the session count and the number of bytes.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topSecurityProtocolsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                                  @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                                  @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                                  @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                                  @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                                  @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds,
                                                  @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                                  @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                                  @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                                  @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return topValues(nzyme, sessions(), RDP.Value.SECURITY_PROTOCOL.getColumn(),
                sc, organizationId, tenantId, timeRangeParameter, filtersParameter, tapIds, orderColumnParam,
                orderDirectionParam, limit, offset);
    }

    @GET
    @Path("/sessions/cookies/top/histogram")
    @Operation(operationId = "findRdpTopCookies", summary = "List top RDP cookies",
            description = "Returns the cookies that clients sent in the most RDP sessions in the time range, together "
                    + "with the session count and the number of bytes. The cookie usually is the start of the user name.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topCookiesHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                        @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                        @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                        @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                        @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                        @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds,
                                        @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                        @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                        @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                        @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return topValues(nzyme, sessions(), RDP.Value.COOKIE.getColumn(),
                sc, organizationId, tenantId, timeRangeParameter, filtersParameter, tapIds, orderColumnParam,
                orderDirectionParam, limit, offset);
    }

    @GET
    @Path("/sessions/udptransports/top/histogram")
    @Operation(operationId = "findRdpTopUdpTransports", summary = "List top RDP UDP transports",
            description = "Returns the kinds of UDP transport, reliable, lossy or both, that the most RDP sessions "
                    + "in the time range used, together with the session count and the number of bytes. Sessions "
                    + "that stayed on TCP are not counted.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topUdpTransportsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                              @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                              @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                              @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                              @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                              @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds,
                                              @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                              @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                              @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                              @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return topValues(nzyme, sessions(), RDP.Value.UDP_TRANSPORT.getColumn(),
                sc, organizationId, tenantId, timeRangeParameter, filtersParameter, tapIds, orderColumnParam,
                orderDirectionParam, limit, offset);
    }

    private RemoteSessionQueries sessions() {
        return nzyme.getEthernet().rdp().sessions();
    }

    private RDPSessionDetailsResponse buildSessionDetails(RDPSessionEntry s, UUID organizationId, UUID tenantId) {
        return RDPSessionDetailsResponse.create(
                s.tcpSessionKey(),
                address(nzyme, organizationId, tenantId, s.client()),
                address(nzyme, organizationId, tenantId, s.server()),
                s.cookie(),
                s.routingToken(),
                s.requestedProtocols(),
                s.clientFlags(),
                s.negotiation(),
                s.securityProtocol(),
                s.negotiationFailure(),
                s.clientName(),
                s.clientBuild(),
                s.keyboardLayout(),
                s.desktopWidth(),
                s.desktopHeight(),
                s.correlationId(),
                s.udpTransport(),
                s.udpBytesCount(),
                s.connectionStatus(),
                s.bytesCount(),
                s.establishedAt(),
                s.terminatedAt(),
                s.mostRecentSegmentTime(),
                s.durationMs()
        );
    }

    private RDPUdpTransportResponse buildUdpTransport(RDPUdpTransportEntry t) {
        return RDPUdpTransportResponse.create(
                t.udpSessionKey(),
                t.tcpSessionKey(),
                t.linkMethod(),
                t.mode(),
                t.handshake(),
                t.requestedVersion(),
                t.version(),
                t.upstreamMtu(),
                t.downstreamMtu(),
                t.correlationId(),
                t.clientAddress(),
                t.clientPort(),
                t.serverAddress(),
                t.serverPort(),
                t.bytesCount(),
                t.establishedAt(),
                t.terminatedAt(),
                t.mostRecentSegmentTime(),
                t.durationMs()
        );
    }

}
