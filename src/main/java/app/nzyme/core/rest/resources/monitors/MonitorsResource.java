package app.nzyme.core.rest.resources.monitors;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.detection.alerts.db.DetectionAlertEntry;
import app.nzyme.core.detection.alerts.db.DetectionAlertTimelineEntry;
import app.nzyme.core.floorplans.db.TenantLocationEntry;
import app.nzyme.core.monitors.MonitorEvaluation;
import app.nzyme.core.monitors.MonitorType;
import app.nzyme.core.monitors.Monitors;
import app.nzyme.core.monitors.db.MonitorEntry;
import app.nzyme.core.rest.TapDataHandlingResource;
import app.nzyme.core.rest.authentication.AssetTagFilterGuard;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.requests.CreateMonitorRequest;
import app.nzyme.core.rest.requests.UpdateMonitorRequest;
import app.nzyme.core.rest.responses.alerts.DetectionAlertTimelineDetailsResponse;
import app.nzyme.core.rest.responses.alerts.DetectionAlertTimelineListResponse;
import app.nzyme.core.rest.responses.monitors.MonitorDetailsResponse;
import app.nzyme.core.rest.responses.monitors.MonitorListResponse;
import app.nzyme.core.util.Tools;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.plugin.Subsystem;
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
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.Duration;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;


@Path("/api/monitors")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Monitors", description = "Monitors turn a saved search filter into a persistent alert condition. "
        + "Nzyme runs each monitor in its configured interval and raises a detection event of the subsystem the "
        + "monitor belongs to (MONITOR_TRIGGERED_ETHERNET, MONITOR_TRIGGERED_DOT11 or MONITOR_TRIGGERED_BLUETOOTH) "
        + "when the number of results in the lookback window is larger than the trigger condition. Monitors exist "
        + "for the Ethernet, WiFi and Bluetooth subsystems.",
        externalDocs = @ExternalDocumentation(description = "Monitors in the Nzyme documentation",
                url = "https://go.nzyme.org/monitors"))
public class MonitorsResource extends TapDataHandlingResource {

    private static final Logger LOG = LogManager.getLogger(MonitorsResource.class);

    private static final int MAXIMUM_FILTERS_LENGTH = 100_000;

    @Inject
    private NzymeNode nzyme;

    @GET
    @Path("/show/{id}")
    @Operation(operationId = "findMonitor", summary = "Get a monitor",
            description = "Returns the configuration and the current state of the monitor. The tap list is reduced "
                    + "to the taps the calling user can access and the response flags partial data when taps were "
                    + "removed this way.")
    @ApiResponse(responseCode = "200", description = "Monitor found.",
            content = @Content(schema = @Schema(implementation = MonitorDetailsResponse.class)))
    @ApiResponse(responseCode = "404", description = "Monitor not found or not accessible by the calling user.", content = @Content)
    public Response findOne(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Monitor UUID.") @PathParam("id") UUID uuid) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        Optional<MonitorEntry> monitor = nzyme.getMonitors().find(uuid);

        if (monitor.isEmpty() || !entityAccessible(user, monitor.get())) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(buildMonitorDetails(user, monitor.get(),
                locationNames(monitor.get().organizationId(), monitor.get().tenantId()))).build();
    }

    @GET
    @Path("/show/{id}/detections/timeline")
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_view" })
    @Operation(operationId = "findMonitorAlertTimeline", summary = "List alert timeline of a monitor",
            description = "Returns the timeline of the monitor triggered alerts of this monitor, most recent period "
                    + "first. A monitor has one alert per location it was set to. The timeline is empty if the "
                    + "monitor never triggered. Requires the alerts_view feature permission.")
    @ApiResponse(responseCode = "200", description = "Timeline found, or the monitor never triggered.",
            content = @Content(schema = @Schema(implementation = DetectionAlertTimelineListResponse.class)))
    @ApiResponse(responseCode = "404", description = "Monitor not found or not accessible by the calling user.", content = @Content)
    public Response findDetectionsTimelineOfMonitor(@Parameter(hidden = true) @Context SecurityContext sc,
                                                    @Parameter(description = "Monitor UUID.") @PathParam("id") UUID uuid,
                                                    @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                                    @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        Optional<MonitorEntry> monitor = nzyme.getMonitors().find(uuid);

        if (monitor.isEmpty() || !entityAccessible(user, monitor.get())) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        MonitorType monitorType;
        try {
            monitorType = MonitorType.valueOf(monitor.get().type());
        } catch (IllegalArgumentException e) {
            LOG.error("Monitor [{}] has unknown type [{}].", monitor.get().uuid(), monitor.get().type());
            return Response.serverError().build();
        }

        List<DetectionAlertEntry> alerts = nzyme.getDetectionAlertService().findAllAlertsByTypeAndAttribute(
                monitor.get().organizationId(),
                monitor.get().tenantId(),
                monitorType.getDetectionType().name(),
                "monitor_uuid",
                monitor.get().uuid().toString(),
                Integer.MAX_VALUE,
                0
        );

        if (alerts.isEmpty()) {
            return Response.ok(DetectionAlertTimelineListResponse.create(0, Collections.emptyList())).build();
        }

        // A monitor has one alert per location it was ever set to.
        List<Long> alertIds = alerts.stream().map(DetectionAlertEntry::id).toList();

        List<DetectionAlertTimelineDetailsResponse> entries = Lists.newArrayList();
        for (DetectionAlertTimelineEntry timelineEntry : nzyme.getDetectionAlertService()
                .findAlertTimeline(alertIds, limit, offset)) {
            Duration duration = new Duration(timelineEntry.seenFrom(), timelineEntry.seenTo());

            entries.add(DetectionAlertTimelineDetailsResponse.create(
                    timelineEntry.seenFrom(),
                    timelineEntry.seenTo(),
                    duration.getStandardSeconds(),
                    Tools.durationToHumanReadable(duration)
            ));
        }

        long total = nzyme.getDetectionAlertService().countAlertTimelineEntries(alertIds);

        return Response.ok(DetectionAlertTimelineListResponse.create(total, entries)).build();
    }

    @GET
    @Path("/type/{monitor_type}")
    @Operation(operationId = "findMonitors", summary = "List monitors of a type",
            description = "Returns all monitors of the requested type that belong to the tenant, ordered by name. "
                    + "The tap list of each monitor is reduced to the taps the calling user can access and partial "
                    + "data is flagged accordingly. The page size cannot be larger than 200.")
    @ApiResponse(responseCode = "200", description = "Monitors found.",
            content = @Content(schema = @Schema(implementation = MonitorListResponse.class)))
    @ApiResponse(responseCode = "400", description = "The page size is larger than 200 or the page offset is negative.", content = @Content)
    @ApiResponse(responseCode = "403", description = "Organization or tenant not accessible by the calling user.", content = @Content)
    public Response findAll(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Type of monitor to list.") @PathParam("monitor_type") MonitorType monitorType,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                            @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                            @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        AuthenticatedUser user = getAuthenticatedUser(sc);

        if (limit > 200 || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        long total = nzyme.getMonitors().countAllMonitorsOfType(monitorType, organizationId, tenantId);
        Map<UUID, String> locationNames = locationNames(organizationId, tenantId);

        List<MonitorDetailsResponse> monitors = Lists.newArrayList();
        for (MonitorEntry m : nzyme.getMonitors()
                .findAllMonitorsOfType(monitorType, organizationId, tenantId, offset, limit)) {
            monitors.add(buildMonitorDetails(user, m, locationNames));
        }

        return Response.ok(MonitorListResponse.create(total, monitors)).build();
    }

    @GET
    @Path("/subsystem/{subsystem}")
    @Operation(operationId = "findMonitorsOfSubsystem", summary = "List monitors of a subsystem",
            description = "Returns all monitors of all monitor types that belong to the requested subsystem and "
                    + "tenant. The result can be narrowed down with a filter definition and sorted by one of the "
                    + "monitor attributes. Without sorting parameters, monitors are ordered by name. The tap list "
                    + "of each monitor is reduced to the taps the calling user can access and partial data is "
                    + "flagged accordingly. The page size cannot be larger than 200.")
    @ApiResponse(responseCode = "200", description = "Monitors found.",
            content = @Content(schema = @Schema(implementation = MonitorListResponse.class)))
    @ApiResponse(responseCode = "400", description = "The page size is larger than 200, the page offset is negative, or the sorting parameters are invalid.", content = @Content)
    @ApiResponse(responseCode = "403", description = "Organization or tenant not accessible by the calling user.", content = @Content)
    public Response findAllOfSubsystem(@Parameter(hidden = true) @Context SecurityContext sc,
                                       @Parameter(description = "Subsystem to list monitors of.") @PathParam("subsystem") Subsystem subsystem,
                                       @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                       @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                                       @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder. Supported fields: name, description, type, enabled, alerted, interval, lookback, trigger_condition, tap_count.") @QueryParam("filters") String filtersParameter,
                                       @Parameter(description = "Sorting column. One of NAME, TYPE, TAPS, INTERVAL, LOOKBACK, TRIGGER_CONDITION, ENABLED, ALERTED, LAST_EVENT, CREATED_AT, UPDATED_AT. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                       @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                       @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                       @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        AuthenticatedUser user = getAuthenticatedUser(sc);

        if (limit > 200 || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        Filters filters = parseFilters(filtersParameter, sc);

        Monitors.OrderColumn orderColumn = Monitors.OrderColumn.NAME;
        OrderDirection orderDirection = OrderDirection.ASC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = Monitors.OrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        List<MonitorType> types = MonitorType.ofSubsystem(subsystem);

        long total = nzyme.getMonitors().countAllMonitorsOfTypes(types, filters, organizationId, tenantId);
        Map<UUID, String> locationNames = locationNames(organizationId, tenantId);

        List<MonitorDetailsResponse> monitors = Lists.newArrayList();
        for (MonitorEntry m : nzyme.getMonitors().findAllMonitorsOfTypes(
                types, filters, orderColumn, orderDirection, organizationId, tenantId, offset, limit)) {
            monitors.add(buildMonitorDetails(user, m, locationNames));
        }

        return Response.ok(MonitorListResponse.create(total, monitors)).build();
    }

    private Map<UUID, String> locationNames(UUID organizationId, UUID tenantId) {
        Map<UUID, String> names = Maps.newHashMap();
        for (TenantLocationEntry location : nzyme.getAuthenticationService()
                .findAllTenantLocations(organizationId, tenantId, Integer.MAX_VALUE, 0)) {
            names.put(location.uuid(), location.name());
        }

        return names;
    }

    // A monitor with filters its list would refuse could be stored and would then fail at every evaluation.
    private Filters monitorFilters(@Nullable String filters, SecurityContext sc, MonitorType type) {
        if (filters != null && filters.length() > MAXIMUM_FILTERS_LENGTH) {
            throw new IllegalArgumentException("The filters of a monitor are too long.");
        }

        Filters parsed = parseFilters(filters, sc);
        FilterSql.generate(parsed, MonitorEvaluation.filterProvider(type));

        return parsed;
    }

    private boolean locationExists(@Nullable UUID locationId, UUID organizationId, UUID tenantId) {
        return locationId == null || nzyme.getAuthenticationService()
                .findTenantLocation(locationId, organizationId, tenantId).isPresent();
    }

    private MonitorDetailsResponse buildMonitorDetails(AuthenticatedUser user,
                                                       MonitorEntry m,
                                                       Map<UUID, String> locationNames) {
        List<UUID> filteredTapUUIDs;
        boolean partialData;
        if (m.taps() == null) {
            filteredTapUUIDs = null;
            partialData = !user.accessAllTenantTaps;
        } else {
            filteredTapUUIDs = parseAndValidateTapIdsDirect(
                    user,
                    nzyme,
                    m.taps()
            );
            partialData = filteredTapUUIDs.size() != m.taps().size();
        }

        return MonitorDetailsResponse.create(
                m.uuid(),
                m.organizationId(),
                m.tenantId(),
                m.enabled(),
                m.type(),
                m.name(),
                m.description(),
                filteredTapUUIDs,
                m.locationId(),
                m.locationId() == null ? null : locationNames.get(m.locationId()),
                m.triggerCondition(),
                m.interval(),
                m.lookback(),
                m.filters(),
                m.alerted(),
                m.status(),
                m.lastRun(),
                m.lastEvent(),
                m.createdAt(),
                m.updatedAt(),
                partialData
        );
    }

    @POST
    @Path("/type/{monitor_type}")
    @Operation(operationId = "createMonitor", summary = "Create a monitor",
            description = "Creates an enabled monitor for the organization and tenant in the request body. Interval "
                    + "and lookback are in minutes, and the monitor triggers when the result count is larger than "
                    + "the trigger condition. Omit the tap list to monitor all taps of the tenant, or, as a user "
                    + "who cannot read all of them, the taps the user can read. The alerts of "
                    + "the monitor are raised at the location in the request body, or without a location if it is "
                    + "omitted. Requires the "
                    + "manage permission of the subsystem the monitor type belongs to, for example "
                    + "dot11_monitoring_manage or bluetooth_monitoring_manage.")
    @ApiResponse(responseCode = "201", description = "Monitor created.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The location does not exist, or the filters are not valid for the monitor type or longer than 100,000 characters.", content = @Content)
    @ApiResponse(responseCode = "403", description = "A referenced tap is not accessible, the tenant is not accessible, or the calling user cannot manage this monitor type.", content = @Content)
    public Response create(@Parameter(hidden = true) @Context SecurityContext sc,
                           @RequestBody(description = "Name, filters, interval, lookback, trigger condition, taps and the owning tenant of the new monitor.", required = true, content = @Content(mediaType = "application/json")) @Valid CreateMonitorRequest req,
                           @Parameter(description = "Type of monitor to create.") @PathParam("monitor_type") MonitorType monitorType) {
        AuthenticatedUser user = getAuthenticatedUser(sc);

        if (!AssetTagFilterGuard.permitted(nzyme, user, req.filters())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        Optional<MonitoredTaps> taps = monitoredTaps(user, req.organizationId(), req.tenantId(), req.taps());
        if (taps.isEmpty()) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }
        List<UUID> tapUuids = taps.get().uuids();

        // Check permissions.
        if (!userHasWritePermissionsForMonitorType(user, req.organizationId(), monitorType)) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (!passedTenantDataAccessible(sc, req.organizationId(), req.tenantId())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (!locationExists(req.locationId(), req.organizationId(), req.tenantId())) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        nzyme.getMonitors().createMonitor(
                monitorType,
                req.name(),
                req.description(),
                tapUuids,
                req.locationId(),
                req.triggerCondition(),
                req.interval(),
                req.lookback(),
                monitorFilters(req.filters(), sc, monitorType),
                req.organizationId(),
                req.tenantId()
        );

        return Response.status(Response.Status.CREATED).build();
    }

    @PUT
    @Path("/show/{id}")
    @Operation(operationId = "updateMonitor", summary = "Update a monitor",
            description = "Updates the monitor in two independent parts: the meta information is only written when "
                    + "name, description, trigger condition, interval and lookback are all present, and the taps "
                    + "and filters are only written when filters are present. The location is part of the meta "
                    + "information and is removed when it is omitted there. Interval and lookback are in "
                    + "minutes. Requires the manage permission of the subsystem the monitor type belongs to.")
    @ApiResponse(responseCode = "200", description = "Monitor updated.", content = @Content)
    @ApiResponse(responseCode = "400", description = "Trigger condition, interval or lookback are out of range, the location does not exist, or the filters are not valid for the monitor type or longer than 100,000 characters.", content = @Content)
    @ApiResponse(responseCode = "403", description = "A referenced tap is not accessible or the calling user cannot manage this monitor type.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Monitor not found or not accessible by the calling user.", content = @Content)
    public Response update(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Monitor UUID.") @PathParam("id") UUID uuid,
                           @RequestBody(description = "The monitor fields to change. All fields are optional.", required = true, content = @Content(mediaType = "application/json")) UpdateMonitorRequest req) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        Optional<MonitorEntry> monitor = nzyme.getMonitors().find(uuid);

        if (monitor.isEmpty() || !entityAccessible(user, monitor.get())) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        // Check permissions.
        if (!userHasWritePermissionsForMonitorType(
                user, monitor.get().organizationId(), MonitorType.valueOf(monitor.get().type()))) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (!AssetTagFilterGuard.permitted(nzyme, user, req.filters())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        // Before anything is written, so that a monitor is not left half updated.
        Filters filters = req.filters() == null || req.filters().isBlank()
                ? null : monitorFilters(req.filters(), sc, MonitorType.valueOf(monitor.get().type()));

        if (req.name() != null && !req.name().isBlank() && req.description() != null
                && req.triggerCondition() != null && req.interval() != null && req.lookback() != null) {

            if (req.triggerCondition() < 0 || req.interval() <= 0 || req.lookback() <= 0) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }

            if (!locationExists(req.locationId(), monitor.get().organizationId(), monitor.get().tenantId())) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }

            nzyme.getMonitors().updateMonitorMetaInformation(
                    monitor.get().uuid(),
                    req.name(),
                    req.description(),
                    req.locationId(),
                    req.triggerCondition(),
                    req.interval(),
                    req.lookback()
            );
        }

        if (filters != null) {
            Optional<MonitoredTaps> taps = monitoredTaps(
                    user, monitor.get().organizationId(), monitor.get().tenantId(), req.taps());
            if (taps.isEmpty()) {
                return Response.status(Response.Status.FORBIDDEN).build();
            }
            List<UUID> tapUuids = taps.get().uuids();

            nzyme.getMonitors().updateMonitorFilterInformation(
                    monitor.get().uuid(), tapUuids, filters
            );
        }

        return Response.ok().build();
    }

    // Without a list, a monitor counts over all taps of its tenant.
    private record MonitoredTaps(@Nullable List<UUID> uuids) { }

    /*
     * A monitor counts over its taps for everybody who reads its alerts, so it only takes taps of its own tenant
     * that the user can read. For a user who cannot read all of them, "all taps" are the taps the user can read.
     * Empty if a tap was named that is none of these.
     */
    private Optional<MonitoredTaps> monitoredTaps(AuthenticatedUser user,
                                                  UUID organizationId,
                                                  UUID tenantId,
                                                  @Nullable List<String> requested) {
        List<UUID> readable = nzyme.getTapManager().allTapUUIDsAccessibleByUser(user, organizationId, tenantId);

        if (requested == null) {
            boolean readsAllTaps = user.isSuperAdministrator() || user.isOrganizationAdministrator()
                    || (user.accessAllTenantTaps && nzyme.getAuthenticationService()
                    .findTapPermissionsOfUser(user.getUserId()).isEmpty());

            return Optional.of(new MonitoredTaps(readsAllTaps ? null : readable));
        }

        List<UUID> taps = Lists.newArrayList();
        for (String tapId : requested) {
            UUID tapUuid = UUID.fromString(tapId);
            if (!readable.contains(tapUuid)) {
                return Optional.empty();
            }

            taps.add(tapUuid);
        }

        return Optional.of(new MonitoredTaps(taps));
    }

    @DELETE
    @Path("/show/{id}")
    @Operation(operationId = "deleteMonitor", summary = "Delete a monitor",
            description = "Requires the manage permission of the subsystem the monitor type belongs to.")
    @ApiResponse(responseCode = "200", description = "Monitor deleted.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The calling user cannot manage this monitor type.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Monitor not found or not accessible by the calling user.", content = @Content)
    public Response delete(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Monitor UUID.") @PathParam("id") UUID uuid) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        Optional<MonitorEntry> monitor = nzyme.getMonitors().find(uuid);

        if (monitor.isEmpty() || !entityAccessible(user, monitor.get())) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        // Check permissions.
        if (!userHasWritePermissionsForMonitorType(
                user, monitor.get().organizationId(), MonitorType.valueOf(monitor.get().type()))) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        nzyme.getMonitors().deleteMonitor(uuid);

        return Response.ok().build();
    }

    private boolean userHasWritePermissionsForMonitorType(AuthenticatedUser user, UUID organizationId, MonitorType monitorType) {
        if (!user.isSuperAdministrator()
                && !(user.isOrganizationAdministrator() && organizationId.equals(user.getOrganizationId()))) {
            // User is not a super admin or admin of the passed org. Check user permissions.
            List<String> userPermissions = nzyme.getAuthenticationService().findPermissionsOfUser(user.getUserId());
            String requiredPermission = monitorType.getRequiredManagePermission();

            if (!userPermissions.contains(requiredPermission)) {
                return false;
            }
        }

        return true;
    }

}
