package app.nzyme.core.rest.resources.ethernet;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.ethernet.vnc.VNC;
import app.nzyme.core.ethernet.vnc.db.VNCSessionEntry;
import app.nzyme.core.ethernet.remote.RemoteSessionQueries;
import app.nzyme.core.rest.RemoteSessionsResource;
import app.nzyme.core.rest.RestHelpers;
import app.nzyme.core.rest.responses.ethernet.vnc.VNCSessionDetailsResponse;
import app.nzyme.core.rest.responses.ethernet.vnc.VNCSessionsListResponse;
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

@Path("/api/ethernet/vnc")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "VNC", description = "VNC sessions that Nzyme taps observed on the network, read from the RFB "
        + "handshake: the protocol versions, the security types the server offered, the one that was used and, where "
        + "the handshake is not encrypted, the outcome of the authentication and the name and size of the shared "
        + "desktop. Each session is keyed by its underlying TCP session.")
public class VNCResource extends RemoteSessionsResource {

    @Inject
    private NzymeNode nzyme;

    @GET
    @Path("/sessions")
    @Operation(operationId = "findVncSessions", summary = "List VNC sessions",
            description = "Returns all VNC sessions observed in the time range, newest established first by default. "
                    + "Each session carries what was read from its handshake and the number of bytes transferred.")
    @ApiResponse(responseCode = "200", description = "Sessions found.",
            content = @Content(schema = @Schema(implementation = VNCSessionsListResponse.class)))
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

        Optional<Order<VNC.OrderColumn>> order = order(
                VNC.OrderColumn.class, VNC.OrderColumn.ESTABLISHED_AT, orderColumnParam, orderDirectionParam
        );
        if (order.isEmpty()) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        long total = sessions().count(timeRange, filters, taps);

        List<VNCSessionDetailsResponse> sessions = Lists.newArrayList();
        for (VNCSessionEntry session : sessions().find(VNCSessionEntry.class, timeRange, filters,
                order.get().column().getExpression(), order.get().direction(), RestHelpers.pageSize(limit),
                Math.max(offset, 0), taps)) {
            sessions.add(buildSessionDetails(session, organizationId, tenantId));
        }

        return Response.ok(VNCSessionsListResponse.create(total, sessions)).build();
    }

    @GET
    @Path("/sessions/show/{session_key}")
    @Operation(operationId = "findVncSession", summary = "Get a VNC session",
            description = "Returns a single VNC session by the session key of the underlying TCP session.")
    @ApiResponse(responseCode = "200", description = "Session found.",
            content = @Content(schema = @Schema(implementation = VNCSessionDetailsResponse.class)))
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

        Optional<VNCSessionEntry> session = sessions().findOne(VNCSessionEntry.class, sessionKey, taps);
        if (session.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(buildSessionDetails(session.get(), organizationId, tenantId)).build();
    }

    @GET
    @Path("/sessions/active/histogram")
    @Operation(operationId = "findVncActiveSessionsHistogram", summary = "Get histogram of active VNC sessions",
            description = "Returns the number of VNC sessions that were active in each bucket of the time range. "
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
    @Operation(operationId = "findVncTopClients", summary = "List top VNC clients",
            description = "Returns the client addresses with the most VNC sessions in the time range, together with "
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
    @Operation(operationId = "findVncTopServers", summary = "List top VNC servers",
            description = "Returns the server addresses with the most VNC sessions in the time range, together with "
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
    @Path("/sessions/securitytypes/top/histogram")
    @Operation(operationId = "findVncTopSecurityTypes", summary = "List top VNC security types",
            description = "Returns the security types that were used by the most VNC sessions in the time range, together "
                    + "with the session count and the number of bytes.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topSecurityTypesHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                              @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                              @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                              @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                              @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                              @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds,
                                              @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                              @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                              @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                              @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return topValues(nzyme, sessions(), VNC.Value.SECURITY_TYPE.getColumn(),
                sc, organizationId, tenantId, timeRangeParameter, filtersParameter, tapIds, orderColumnParam,
                orderDirectionParam, limit, offset);
    }

    @GET
    @Path("/sessions/desktopnames/top/histogram")
    @Operation(operationId = "findVncTopDesktopNames", summary = "List top VNC desktop names",
            description = "Returns the desktop names that servers announced in the most VNC sessions in the time range, "
                    + "together with the session count and the number of bytes.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topDesktopNamesHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                             @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                             @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                             @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                             @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                             @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds,
                                             @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                             @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                             @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                             @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return topValues(nzyme, sessions(), VNC.Value.DESKTOP_NAME.getColumn(),
                sc, organizationId, tenantId, timeRangeParameter, filtersParameter, tapIds, orderColumnParam,
                orderDirectionParam, limit, offset);
    }

    private RemoteSessionQueries sessions() {
        return nzyme.getEthernet().vnc().sessions();
    }

    private VNCSessionDetailsResponse buildSessionDetails(VNCSessionEntry s, UUID organizationId, UUID tenantId) {
        return VNCSessionDetailsResponse.create(
                s.tcpSessionKey(),
                address(nzyme, organizationId, tenantId, s.client()),
                address(nzyme, organizationId, tenantId, s.server()),
                s.clientVersion(),
                s.serverVersion(),
                s.securityTypesOffered(),
                s.securityType(),
                s.authentication(),
                s.failureReason(),
                s.desktopName(),
                s.framebufferWidth(),
                s.framebufferHeight(),
                s.reverseConnection(),
                s.connectionStatus(),
                s.bytesCount(),
                s.establishedAt(),
                s.terminatedAt(),
                s.mostRecentSegmentTime(),
                s.durationMs()
        );
    }

}
