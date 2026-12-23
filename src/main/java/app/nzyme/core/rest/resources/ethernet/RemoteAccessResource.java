package app.nzyme.core.rest.resources.ethernet;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.ethernet.remote.RemoteAccess;
import app.nzyme.core.ethernet.remote.RemoteAccessField;
import app.nzyme.core.ethernet.remote.RemoteAccessProtocol;
import app.nzyme.core.ethernet.remote.RemoteSessionQueries;
import app.nzyme.core.ethernet.remote.db.RemoteAccessSessionEntry;
import app.nzyme.core.rest.RemoteSessionsResource;
import app.nzyme.core.rest.RestHelpers;
import app.nzyme.core.rest.responses.ethernet.remoteaccess.RemoteAccessFieldResponse;
import app.nzyme.core.rest.responses.ethernet.remoteaccess.RemoteAccessProtocolResponse;
import app.nzyme.core.rest.responses.ethernet.remoteaccess.RemoteAccessProtocolsListResponse;
import app.nzyme.core.rest.responses.ethernet.remoteaccess.RemoteAccessSessionDetailsResponse;
import app.nzyme.core.rest.responses.ethernet.remoteaccess.RemoteAccessSessionsListResponse;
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

@Path("/api/ethernet/remoteaccess")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Remote Access", description = "Sessions of the remote access protocols Telnet, rlogin, "
        + "WinRM and IPMI that Nzyme taps observed on the network. All of them share these "
        + "endpoints and differ in the fields that are read from a session, which the protocols endpoint lists. "
        + "Each session is keyed by its underlying TCP session or UDP conversation.")
public class RemoteAccessResource extends RemoteSessionsResource {

    private static final String NOT_FOUND = "Protocol, organization or tenant not found, or not accessible by the "
            + "calling user.";

    @Inject
    private NzymeNode nzyme;

    @GET
    @Path("/protocols")
    @Operation(operationId = "findRemoteAccessProtocols", summary = "List remote access protocols",
            description = "Returns the protocols these endpoints serve, each with the fields that are read from its "
                    + "sessions. The fields are the attributes of a session, and their names are valid in filters and "
                    + "as sorting column.")
    @ApiResponse(responseCode = "200", description = "Protocols found.",
            content = @Content(schema = @Schema(implementation = RemoteAccessProtocolsListResponse.class)))
    public Response protocols() {
        List<RemoteAccessProtocolResponse> protocols = Lists.newArrayList();
        for (RemoteAccessProtocol protocol : RemoteAccessProtocol.values()) {
            List<RemoteAccessFieldResponse> fields = Lists.newArrayList();
            for (RemoteAccessField field : protocol.fields()) {
                fields.add(RemoteAccessFieldResponse.create(
                        field.name(),
                        field.title(),
                        field.type().name(),
                        field.values() == null ? null : field.values().stream().sorted().toList()
                ));
            }

            protocols.add(RemoteAccessProtocolResponse.create(
                    protocol.id(), protocol.title(), protocol.l4Type().name(), fields
            ));
        }

        return Response.ok(RemoteAccessProtocolsListResponse.create(protocols)).build();
    }

    @GET
    @Path("/{protocol}/sessions")
    @Operation(operationId = "findRemoteAccessSessions", summary = "List sessions of a remote access protocol",
            description = "Returns all sessions of the protocol observed in the time range, newest established first "
                    + "by default. Each session carries what was read from it and the number of bytes transferred.")
    @ApiResponse(responseCode = "200", description = "Sessions found.",
            content = @Content(schema = @Schema(implementation = RemoteAccessSessionsListResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = NOT_FOUND, content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response sessions(@Parameter(hidden = true) @Context SecurityContext sc,
                             @Parameter(description = "Protocol, as listed by the protocols endpoint.") @PathParam("protocol") String protocolId,
                             @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                             @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                             @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                             @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                             @Parameter(description = "Sorting column: session_id, client_address, client_mac, server_address, server_mac, connection_status, bytes_count, established_at, duration or the name of a field of the protocol. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                             @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                             @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                             @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                             @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        Optional<RemoteAccessProtocol> protocol = RemoteAccessProtocol.ofId(protocolId);
        if (protocol.isEmpty() || !passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        String orderExpression;
        OrderDirection orderDirection;
        if (orderColumnParam == null || orderDirectionParam == null) {
            orderExpression = RemoteAccess.orderExpression(protocol.get(), "established_at").orElseThrow();
            orderDirection = OrderDirection.DESC;
        } else {
            Optional<String> expression = RemoteAccess.orderExpression(protocol.get(), orderColumnParam.toLowerCase());
            if (expression.isEmpty()) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }

            try {
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }

            orderExpression = expression.get();
        }

        RemoteSessionQueries queries = nzyme.getEthernet().remoteAccess().sessions(protocol.get());

        long total = queries.count(timeRange, filters, taps);

        List<RemoteAccessSessionDetailsResponse> sessions = Lists.newArrayList();
        for (RemoteAccessSessionEntry session : queries.find(nzyme.getEthernet().remoteAccess().mapper(protocol.get()),
                timeRange, filters, orderExpression, orderDirection, RestHelpers.pageSize(limit), Math.max(offset, 0),
                taps)) {
            sessions.add(buildSessionDetails(protocol.get(), session, organizationId, tenantId));
        }

        return Response.ok(RemoteAccessSessionsListResponse.create(total, sessions)).build();
    }

    @GET
    @Path("/{protocol}/sessions/show/{session_key}")
    @Operation(operationId = "findRemoteAccessSession", summary = "Get a session of a remote access protocol",
            description = "Returns a single session by the session key of the underlying TCP session or UDP "
                    + "conversation.")
    @ApiResponse(responseCode = "200", description = "Session found.",
            content = @Content(schema = @Schema(implementation = RemoteAccessSessionDetailsResponse.class)))
    @ApiResponse(responseCode = "404", description = "Session or protocol not found, or organization or tenant not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response session(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Protocol, as listed by the protocols endpoint.") @PathParam("protocol") String protocolId,
                            @Parameter(description = "Session key of the underlying TCP session or UDP conversation.") @PathParam("session_key") String sessionKey,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        List<UUID> taps = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, tapIds);

        Optional<RemoteAccessProtocol> protocol = RemoteAccessProtocol.ofId(protocolId);
        if (protocol.isEmpty() || !passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<RemoteAccessSessionEntry> session = nzyme.getEthernet().remoteAccess().sessions(protocol.get())
                .findOne(nzyme.getEthernet().remoteAccess().mapper(protocol.get()), sessionKey, taps);
        if (session.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(buildSessionDetails(protocol.get(), session.get(), organizationId, tenantId)).build();
    }

    @GET
    @Path("/{protocol}/sessions/active/histogram")
    @Operation(operationId = "findRemoteAccessActiveSessionsHistogram",
            summary = "Get histogram of active sessions of a remote access protocol",
            description = "Returns the number of sessions of the protocol that were active in each bucket of the time "
                    + "range. The bucket size is chosen automatically based on the length of the time range.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = NumericHistogramResponse.class)))
    @ApiResponse(responseCode = "404", description = "Protocol not found.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response activeSessionsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                            @Parameter(description = "Protocol, as listed by the protocols endpoint.") @PathParam("protocol") String protocolId,
                                            @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                            @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                            @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds) {
        Optional<RemoteAccessProtocol> protocol = RemoteAccessProtocol.ofId(protocolId);
        if (protocol.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return activeSessionsHistogram(nzyme, nzyme.getEthernet().remoteAccess().sessions(protocol.get()), sc,
                timeRangeParameter, filtersParameter, tapIds);
    }

    @GET
    @Path("/{protocol}/sessions/clients/top/histogram")
    @Operation(operationId = "findRemoteAccessTopClients", summary = "List top clients of a remote access protocol",
            description = "Returns the client addresses with the most sessions of the protocol in the time range, together "
                    + "with the session count and the number of bytes.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = NOT_FOUND, content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topClientsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                        @Parameter(description = "Protocol, as listed by the protocols endpoint.") @PathParam("protocol") String protocolId,
                                        @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                        @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                        @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                        @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                        @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds,
                                        @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                        @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                        @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                        @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return topAddresses(protocolId, RemoteSessionQueries.Side.CLIENT, sc, organizationId, tenantId,
                timeRangeParameter, filtersParameter, tapIds, orderColumnParam, orderDirectionParam, limit, offset);
    }

    @GET
    @Path("/{protocol}/sessions/servers/top/histogram")
    @Operation(operationId = "findRemoteAccessTopServers", summary = "List top servers of a remote access protocol",
            description = "Returns the server addresses with the most sessions of the protocol in the time range, together "
                    + "with the session count and the number of bytes.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = NOT_FOUND, content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topServersHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                        @Parameter(description = "Protocol, as listed by the protocols endpoint.") @PathParam("protocol") String protocolId,
                                        @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                        @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                        @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                        @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                        @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds,
                                        @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                        @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                        @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                        @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return topAddresses(protocolId, RemoteSessionQueries.Side.SERVER, sc, organizationId, tenantId,
                timeRangeParameter, filtersParameter, tapIds, orderColumnParam, orderDirectionParam, limit, offset);
    }

    @GET
    @Path("/{protocol}/sessions/fields/{field}/top/histogram")
    @Operation(operationId = "findRemoteAccessTopFieldValues", summary = "List top values of a field of a remote access protocol",
            description = "Returns the values of the field that the most sessions of the protocol had in the time range, "
                    + "together with the session count and the number of bytes. Sessions without a value of the field "
                    + "are not counted.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = NOT_FOUND, content = @Content)
    @ApiResponse(responseCode = "422", description = "The data of the time range took too long to read. Select a shorter time range or fewer taps.", content = @Content)
    public Response topValuesHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                       @Parameter(description = "Protocol, as listed by the protocols endpoint.") @PathParam("protocol") String protocolId,
                                       @Parameter(description = "Name of a field of the protocol.") @PathParam("field") String fieldName,
                                       @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                       @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                       @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                       @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                       @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String tapIds,
                                       @Parameter(description = "Sorting column. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                       @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                       @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                       @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        Optional<RemoteAccessProtocol> protocol = RemoteAccessProtocol.ofId(protocolId);
        if (protocol.isEmpty() || protocol.get().field(fieldName).isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return topValues(nzyme, nzyme.getEthernet().remoteAccess().sessions(protocol.get()),
                protocol.get().field(fieldName).get().name(), sc, organizationId, tenantId, timeRangeParameter,
                filtersParameter, tapIds, orderColumnParam, orderDirectionParam, limit, offset);
    }

    private Response topAddresses(String protocolId,
                                  RemoteSessionQueries.Side side,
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
        Optional<RemoteAccessProtocol> protocol = RemoteAccessProtocol.ofId(protocolId);
        if (protocol.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return topAddresses(nzyme, nzyme.getEthernet().remoteAccess().sessions(protocol.get()),
                protocol.get().l4Type(), side, sc, organizationId, tenantId, timeRangeParameter, filtersParameter,
                tapIds, orderColumnParam, orderDirectionParam, limit, offset);
    }

    private RemoteAccessSessionDetailsResponse buildSessionDetails(RemoteAccessProtocol protocol,
                                                                   RemoteAccessSessionEntry s,
                                                                   UUID organizationId,
                                                                   UUID tenantId) {
        return RemoteAccessSessionDetailsResponse.create(
                s.sessionKey(),
                protocol.id(),
                address(nzyme, organizationId, tenantId, protocol.l4Type(), s.client()),
                address(nzyme, organizationId, tenantId, protocol.l4Type(), s.server()),
                s.attributes(),
                s.connectionStatus(),
                s.bytesCount(),
                s.establishedAt(),
                s.terminatedAt(),
                s.mostRecentSegmentTime(),
                s.durationMs()
        );
    }

}
