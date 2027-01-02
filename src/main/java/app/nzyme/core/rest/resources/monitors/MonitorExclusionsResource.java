package app.nzyme.core.rest.resources.monitors;

import app.nzyme.core.monitors.MonitorExclusions;
import app.nzyme.core.monitors.db.MonitorEntry;
import app.nzyme.core.rest.authentication.AssetTagFilterGuard;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.requests.MonitorExclusionRequest;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.rest.responses.monitors.MonitorExclusionResponse;
import app.nzyme.core.rest.responses.monitors.MonitorExclusionsListResponse;
import app.nzyme.core.util.NameInput;
import app.nzyme.plugin.rest.security.PermissionLevel;
import app.nzyme.plugin.rest.security.RESTSecured;
import io.swagger.v3.oas.annotations.ExternalDocumentation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Path("/api/monitors/exclusions")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Monitor Exclusions", description = "An exclusion of a monitor from Nzyme Connect is a set of filters "
        + "on the fields of the monitor type. What matches an enabled exclusion is not counted by the monitor, so "
        + "a monitor can be fitted to an environment without changing the filters of its definition. A monitor "
        + "can have up to 50 exclusions. They apply from the next evaluation of the monitor and are deleted with "
        + "it. Monitors that a user created have no exclusions: their filters can be changed.",
        externalDocs = @ExternalDocumentation(description = "Monitor exclusions in the Nzyme documentation",
                url = "https://go.nzyme.org/connect-monitors-exclusions"))
public class MonitorExclusionsResource extends MonitorHandlingResource {

    @GET
    @Path("/monitor/{monitor_uuid}")
    @Operation(operationId = "findMonitorExclusions", summary = "List the exclusions of a monitor",
            description = "Returns all exclusions of the monitor, sorted by name. Who created an exclusion is null "
                    + "for a user who cannot manage the monitor.")
    @ApiResponse(responseCode = "200", description = "Exclusions found.",
            content = @Content(schema = @Schema(implementation = MonitorExclusionsListResponse.class)))
    @ApiResponse(responseCode = "404", description = "Monitor not found or not accessible by the calling user.", content = @Content)
    public Response findAll(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Monitor UUID.") @PathParam("monitor_uuid") UUID monitorUuid) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        Optional<MonitorEntry> monitor = accessibleMonitor(user, monitorUuid);
        if (monitor.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        boolean manages = canManage(user, monitor.get());
        List<MonitorExclusionResponse> exclusions = nzyme.getMonitors().exclusions()
                .findAllOfMonitor(monitor.get().id()).stream()
                .map(exclusion -> toResponse(exclusion, monitor.get(), manages))
                .toList();

        return Response.ok(MonitorExclusionsListResponse.create(
                exclusions.size(), MonitorExclusions.MAX_PER_MONITOR, exclusions)).build();
    }

    @GET
    @Path("/monitor/{monitor_uuid}/show/{exclusion_uuid}")
    @Operation(operationId = "findMonitorExclusion", summary = "Get an exclusion of a monitor")
    @ApiResponse(responseCode = "200", description = "Exclusion found.",
            content = @Content(schema = @Schema(implementation = MonitorExclusionResponse.class)))
    @ApiResponse(responseCode = "404", description = "Monitor or exclusion not found, or not accessible by the calling user.", content = @Content)
    public Response findOne(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Monitor UUID.") @PathParam("monitor_uuid") UUID monitorUuid,
                            @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        Optional<MonitorEntry> monitor = accessibleMonitor(user, monitorUuid);
        if (monitor.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<MonitorExclusions.Exclusion> exclusion = exclusionOf(monitor.get(), exclusionUuid);
        if (exclusion.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(toResponse(exclusion.get(), monitor.get(), canManage(user, monitor.get()))).build();
    }

    @POST
    @Path("/monitor/{monitor_uuid}")
    @Operation(operationId = "createMonitorExclusion", summary = "Create an exclusion of a monitor",
            description = "Creates an exclusion of a monitor from Nzyme Connect. The filters are checked together "
                    + "with the filters of the monitor and its other enabled exclusions, which are run as one "
                    + "query: together they can have 500 filters and 32 regular expressions. Requires the manage "
                    + "permission of the subsystem the monitor type belongs to.")
    @ApiResponse(responseCode = "201", description = "Exclusion created.",
            content = @Content(schema = @Schema(implementation = MonitorExclusionResponse.class)))
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The calling user cannot manage this monitor type or cannot access all taps the monitor counts over, or the filters name an asset tag the user cannot access.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Monitor not found or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid name, description or filters, the monitor was created by a user, or the monitor has 50 exclusions. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response create(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Monitor UUID.") @PathParam("monitor_uuid") UUID monitorUuid,
                           @RequestBody(description = "The exclusion.", required = true, content = @Content(mediaType = "application/json")) MonitorExclusionRequest req) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        Optional<MonitorEntry> monitor = accessibleMonitor(user, monitorUuid);
        if (monitor.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!canManage(user, monitor.get())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (!readsTapsOf(user, monitor.get())) {
            return tapsNotReadable();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (!AssetTagFilterGuard.permitted(nzyme, user, req.filters())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (!monitor.get().fromConnect()) {
            return unprocessable("Only monitors from Nzyme Connect have exclusions.");
        }

        MonitorExclusions.Exclusion created;
        try {
            created = nzyme.getMonitors().exclusions().create(
                    monitor.get(),
                    NameInput.name(req.name(), MonitorExclusions.MAX_NAME_LENGTH),
                    NameInput.description(req.description(), MonitorExclusions.MAX_DESCRIPTION_LENGTH),
                    req.enabled() == null || req.enabled(),
                    req.filters(),
                    user.getUserId(),
                    user.getName(),
                    user.getEmail()
            );
        } catch (MonitorExclusions.MonitorNotFoundException e) {
            return Response.status(Response.Status.NOT_FOUND).build();
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        return Response.status(Response.Status.CREATED).entity(toResponse(created, monitor.get(), true)).build();
    }

    @PUT
    @Path("/monitor/{monitor_uuid}/show/{exclusion_uuid}")
    @Operation(operationId = "updateMonitorExclusion", summary = "Update an exclusion of a monitor",
            description = "Replaces name, description and filters of the exclusion. Requires the manage permission "
                    + "of the subsystem the monitor type belongs to.")
    @ApiResponse(responseCode = "200", description = "Exclusion updated.",
            content = @Content(schema = @Schema(implementation = MonitorExclusionResponse.class)))
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The calling user cannot manage this monitor type or cannot access all taps the monitor counts over, or the filters name an asset tag the user cannot access.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Monitor or exclusion not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid name, description or filters. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response update(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Monitor UUID.") @PathParam("monitor_uuid") UUID monitorUuid,
                           @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid,
                           @RequestBody(description = "The exclusion.", required = true, content = @Content(mediaType = "application/json")) MonitorExclusionRequest req) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        Optional<MonitorEntry> monitor = accessibleMonitor(user, monitorUuid);
        if (monitor.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!canManage(user, monitor.get())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (!readsTapsOf(user, monitor.get())) {
            return tapsNotReadable();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (!AssetTagFilterGuard.permitted(nzyme, user, req.filters())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        Optional<MonitorExclusions.Exclusion> updated;
        try {
            updated = nzyme.getMonitors().exclusions().update(
                    monitor.get(),
                    exclusionUuid,
                    NameInput.name(req.name(), MonitorExclusions.MAX_NAME_LENGTH),
                    NameInput.description(req.description(), MonitorExclusions.MAX_DESCRIPTION_LENGTH),
                    req.filters()
            );
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        if (updated.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(toResponse(updated.get(), monitor.get(), true)).build();
    }

    @PUT
    @Path("/monitor/{monitor_uuid}/show/{exclusion_uuid}/enabled/{enabled}")
    @Operation(operationId = "setMonitorExclusionEnabled", summary = "Enable or disable an exclusion of a monitor",
            description = "What a disabled exclusion matches is counted by the monitor again. Requires the manage "
                    + "permission of the subsystem the monitor type belongs to.")
    @ApiResponse(responseCode = "200", description = "Exclusion enabled or disabled.",
            content = @Content(schema = @Schema(implementation = MonitorExclusionResponse.class)))
    @ApiResponse(responseCode = "400", description = "The enabled parameter is neither true nor false.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The calling user cannot manage this monitor type or cannot access all taps the monitor counts over.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Monitor or exclusion not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The exclusion cannot be enabled together with the other exclusions of the monitor. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response setEnabled(@Parameter(hidden = true) @Context SecurityContext sc,
                               @Parameter(description = "Monitor UUID.") @PathParam("monitor_uuid") UUID monitorUuid,
                               @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid,
                               @Parameter(description = "true or false.") @PathParam("enabled") String enabledParam) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        Optional<MonitorEntry> monitor = accessibleMonitor(user, monitorUuid);
        if (monitor.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!canManage(user, monitor.get())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (!readsTapsOf(user, monitor.get())) {
            return tapsNotReadable();
        }

        if (!"true".equals(enabledParam) && !"false".equals(enabledParam)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Optional<MonitorExclusions.Exclusion> updated;
        try {
            updated = nzyme.getMonitors().exclusions()
                    .setEnabled(monitor.get(), exclusionUuid, "true".equals(enabledParam));
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        if (updated.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(toResponse(updated.get(), monitor.get(), true)).build();
    }

    @DELETE
    @Path("/monitor/{monitor_uuid}/show/{exclusion_uuid}")
    @Operation(operationId = "deleteMonitorExclusion", summary = "Delete an exclusion of a monitor",
            description = "What the exclusion matched is counted by the monitor again. Requires the manage "
                    + "permission of the subsystem the monitor type belongs to.")
    @ApiResponse(responseCode = "200", description = "Exclusion deleted.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The calling user cannot manage this monitor type or cannot access all taps the monitor counts over.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Monitor or exclusion not found, or not accessible by the calling user.", content = @Content)
    public Response delete(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Monitor UUID.") @PathParam("monitor_uuid") UUID monitorUuid,
                           @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        Optional<MonitorEntry> monitor = accessibleMonitor(user, monitorUuid);
        if (monitor.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!canManage(user, monitor.get())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (!readsTapsOf(user, monitor.get())) {
            return tapsNotReadable();
        }

        if (exclusionOf(monitor.get(), exclusionUuid).isEmpty()
                || !nzyme.getMonitors().exclusions().delete(
                        exclusionUuid, monitor.get().organizationId(), monitor.get().tenantId())) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok().build();
    }

    private Optional<MonitorEntry> accessibleMonitor(AuthenticatedUser user, UUID monitorUuid) {
        return nzyme.getMonitors().find(monitorUuid).filter(monitor -> entityAccessible(user, monitor));
    }

    private Optional<MonitorExclusions.Exclusion> exclusionOf(MonitorEntry monitor, UUID exclusionUuid) {
        return nzyme.getMonitors().exclusions()
                .find(exclusionUuid, monitor.organizationId(), monitor.tenantId())
                .filter(exclusion -> exclusion.monitorId() == monitor.id());
    }

    private static MonitorExclusionResponse toResponse(MonitorExclusions.Exclusion exclusion,
                                                       MonitorEntry monitor,
                                                       boolean manages) {
        return MonitorExclusionResponse.create(
                exclusion.uuid(),
                monitor.uuid(),
                exclusion.name(),
                exclusion.description(),
                exclusion.enabled(),
                exclusion.filters(),
                manages ? exclusion.createdByName() : null,
                exclusion.createdAt(),
                exclusion.updatedAt()
        );
    }

    private static Response unprocessable(String message) {
        return Response.status(422).entity(ErrorResponse.create(message)).build();
    }

}
