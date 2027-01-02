package app.nzyme.core.rest.resources.monitors;

import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.detection.alerts.db.DetectionAlertEntry;
import app.nzyme.core.detection.alerts.db.DetectionAlertTimelineEntry;
import app.nzyme.core.monitors.connect.MonitorDefinitions;
import app.nzyme.core.monitors.MonitorSource;
import app.nzyme.core.monitors.MonitorEvaluation;
import app.nzyme.core.monitors.MonitorType;
import app.nzyme.core.monitors.Monitors;
import app.nzyme.core.monitors.db.MonitorEntry;
import app.nzyme.core.rest.authentication.AssetTagFilterGuard;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.RestHelpers;
import app.nzyme.core.rest.requests.CreateMonitorRequest;
import app.nzyme.core.rest.requests.UUIDListRequest;
import app.nzyme.core.rest.requests.UpdateMonitorRequest;
import app.nzyme.core.rest.requests.UpdateMonitorTapsRequest;
import app.nzyme.core.rest.responses.alerts.DetectionAlertTimelineDetailsResponse;
import app.nzyme.core.rest.responses.alerts.DetectionAlertTimelineListResponse;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.rest.responses.monitors.MonitorDetailsResponse;
import app.nzyme.core.rest.responses.monitors.MonitorListResponse;
import app.nzyme.core.rest.responses.monitors.MonitorsBulkActionResponse;
import app.nzyme.core.util.Tools;
import app.nzyme.core.util.filters.FilterParser;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterValueCheck;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.plugin.Subsystem;
import app.nzyme.plugin.rest.security.PermissionLevel;
import app.nzyme.plugin.rest.security.RESTSecured;
import com.google.common.collect.Lists;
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
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;


@Path("/api/monitors")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Monitors", description = "Monitors turn a saved search filter into a persistent alert condition. "
        + "Nzyme runs each monitor in its configured interval and raises a detection event of the subsystem the "
        + "monitor belongs to (MONITOR_TRIGGERED_ETHERNET, MONITOR_TRIGGERED_DOT11 or MONITOR_TRIGGERED_BLUETOOTH) "
        + "when the number of results in the lookback window is larger than the trigger condition. Monitors exist "
        + "for the Ethernet, WiFi and Bluetooth subsystems. A monitor is either created by a user from a filter "
        + "(source CUSTOM) or is the monitor of a monitor definition of Nzyme Connect that was enabled for the "
        + "tenant (source CONNECT). A disabled monitor is not evaluated.",
        externalDocs = @ExternalDocumentation(description = "Monitors in the Nzyme documentation",
                url = "https://go.nzyme.org/monitors"))
public class MonitorsResource extends MonitorHandlingResource {

    private enum BulkAction {
        ENABLE, DISABLE, ENABLE_ALERTING, DISABLE_ALERTING, DELETE
    }

    private static final Logger LOG = LogManager.getLogger(MonitorsResource.class);

    private static final int MAXIMUM_FILTERS_LENGTH = 100_000;

    @GET
    @Path("/show/{id}")
    @Operation(operationId = "findMonitor", summary = "Get a monitor",
            description = "Returns the configuration and the current state of the monitor. The tap list is reduced "
                    + "to the taps the calling user can access and the response flags partial data when taps were "
                    + "removed this way. A monitor from Nzyme Connect also has the filters it counts with, which "
                    + "are its filters without what its enabled exclusions match.")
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
                locationNames(monitor.get().organizationId(), monitor.get().tenantId()),
                nzyme.getMonitors().exclusions().findAllOfMonitor(monitor.get().id()))).build();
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
    @ApiResponse(responseCode = "400", description = "The page size is larger than 200, the page offset is negative, or the source or sorting parameters are invalid.", content = @Content)
    @ApiResponse(responseCode = "403", description = "Organization or tenant not accessible by the calling user.", content = @Content)
    public Response findAllOfSubsystem(@Parameter(hidden = true) @Context SecurityContext sc,
                                       @Parameter(description = "Subsystem to list monitors of.") @PathParam("subsystem") Subsystem subsystem,
                                       @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                       @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                                       @Parameter(description = "Source to list monitors of, CUSTOM or CONNECT. Omit for the monitors of both.") @QueryParam("source") @Nullable String sourceParam,
                                       @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder. Supported fields: name, description, type, source, enabled, alerting_enabled, alerted, interval, lookback, trigger_condition, tap_count.") @QueryParam("filters") String filtersParameter,
                                       @Parameter(description = "Sorting column. One of NAME, TYPE, SOURCE, TAPS, INTERVAL, LOOKBACK, TRIGGER_CONDITION, ENABLED, ALERTING_ENABLED, ALERTED, LAST_EVENT, CREATED_AT, UPDATED_AT. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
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

        MonitorSource source = null;
        if (sourceParam != null) {
            try {
                source = MonitorSource.valueOf(sourceParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        List<MonitorType> types = MonitorType.ofSubsystem(subsystem);

        long total = nzyme.getMonitors().countAllMonitorsOfTypes(types, source, filters, organizationId, tenantId);
        Map<UUID, String> locationNames = locationNames(organizationId, tenantId);

        List<MonitorDetailsResponse> monitors = Lists.newArrayList();
        for (MonitorEntry m : nzyme.getMonitors().findAllMonitorsOfTypes(
                types, source, filters, orderColumn, orderDirection, organizationId, tenantId, offset, limit)) {
            monitors.add(buildMonitorDetails(user, m, locationNames));
        }

        return Response.ok(MonitorListResponse.create(total, monitors)).build();
    }

    // A monitor with filters its list would refuse could be stored and would then fail at every evaluation.
    private Filters monitorFilters(@Nullable String filters, SecurityContext sc, MonitorType type) {
        if (filters != null && filters.length() > MAXIMUM_FILTERS_LENGTH) {
            throw new IllegalArgumentException("The filters of a monitor are too long.");
        }

        if (FilterParser.reference(filters).isPresent()) {
            throw new IllegalArgumentException("A monitor is stored with filters of its own.");
        }

        Filters parsed = parseFilters(filters, sc);
        FilterValueCheck.check(nzyme.getDatabase(), parsed,
                FilterSql.generate(parsed, MonitorEvaluation.filterProvider(type)));

        // Read again as it is read later: the shape from before groups existed can hold a field without conditions.
        parseFilters(FilterParser.serialize(parsed), sc);

        return parsed;
    }

    private static Response unusableValue(FilterValueCheck.InvalidValueException e) {
        return Response.status(422)
                .entity(ErrorResponse.create("A value of the filters cannot be used: " + e.getMessage()))
                .build();
    }

    private boolean locationExists(@Nullable UUID locationId, UUID organizationId, UUID tenantId) {
        return locationId == null || nzyme.getAuthenticationService()
                .findTenantLocation(locationId, organizationId, tenantId).isPresent();
    }

    @POST
    @Path("/type/{monitor_type}")
    @Operation(operationId = "createMonitor", summary = "Create a monitor",
            description = "Creates an enabled monitor for the organization and tenant in the request body. Interval "
                    + "and lookback are in minutes, and the monitor triggers when the result count is larger than "
                    + "the trigger condition. Omit the tap list to monitor all taps of the tenant, or, as a user "
                    + "who cannot read all of them, the taps the user can read. The alerts of "
                    + "the monitor are raised at the location in the request body, or without a location if it is "
                    + "omitted. A monitor that is created with alerting disabled is evaluated and shows that "
                    + "it triggered, but raises no alerts. Requires the "
                    + "manage permission of the subsystem the monitor type belongs to, for example "
                    + "dot11_monitoring_manage or bluetooth_monitoring_manage.")
    @ApiResponse(responseCode = "201", description = "Monitor created.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The location does not exist, or the filters are not valid for the monitor type or longer than 100,000 characters.", content = @Content)
    @ApiResponse(responseCode = "403", description = "A referenced tap is not accessible, the tenant is not accessible, or the calling user cannot manage this monitor type.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The filters hold a value the database cannot use, for example a regular expression that does not compile or has a back reference, or the monitor would count over no tap. The message names the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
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

        if (countsNothing(taps.get())) {
            return monitorNeedsTaps();
        }

        if (!locationExists(req.locationId(), req.organizationId(), req.tenantId())) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Filters filters;
        try {
            filters = monitorFilters(req.filters(), sc, monitorType);
        } catch (FilterValueCheck.InvalidValueException e) {
            return unusableValue(e);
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
                req.alertingEnabled() == null || req.alertingEnabled(),
                filters,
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
                    + "minutes. A monitor from Nzyme Connect keeps the name, description and filters of its "
                    + "definition: name and description in the request are ignored and filters are refused. Its "
                    + "trigger condition, interval and lookback stop following the definition once they differ "
                    + "from it. Alerting is written on its own when it is present. Requires the manage permission of the subsystem the monitor type belongs to.")
    @ApiResponse(responseCode = "200", description = "Monitor updated.", content = @Content)
    @ApiResponse(responseCode = "400", description = "Trigger condition, interval or lookback are out of range, the location does not exist, the filters are not valid for the monitor type or longer than 100,000 characters, or filters were sent for a monitor from Nzyme Connect.", content = @Content)
    @ApiResponse(responseCode = "403", description = "A referenced tap is not accessible, the calling user cannot manage this monitor type, or the monitor is changed without new filters and counts over taps the user cannot access.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Monitor not found or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The filters hold a value the database cannot use, for example a regular expression that does not compile or has a back reference, or the monitor would count over no tap. The message names the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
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

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (!AssetTagFilterGuard.permitted(nzyme, user, req.filters())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (monitor.get().fromConnect()) {
            return readsTapsOf(user, monitor.get()) ? updateConnectMonitor(monitor.get(), req) : tapsNotReadable();
        }

        // With new filters, the monitor is moved to taps the user can access.
        if ((req.filters() == null || req.filters().isBlank()) && !readsTapsOf(user, monitor.get())) {
            return tapsNotReadable();
        }

        // Filters and taps are checked before anything is written, so that a monitor is not left half updated.
        Filters filters;
        try {
            filters = req.filters() == null || req.filters().isBlank()
                    ? null : monitorFilters(req.filters(), sc, MonitorType.valueOf(monitor.get().type()));
        } catch (FilterValueCheck.InvalidValueException e) {
            return unusableValue(e);
        }

        Optional<MonitoredTaps> taps = Optional.empty();
        if (filters != null) {
            taps = monitoredTaps(user, monitor.get().organizationId(), monitor.get().tenantId(), req.taps());
            if (taps.isEmpty()) {
                return Response.status(Response.Status.FORBIDDEN).build();
            }

            if (countsNothing(taps.get())) {
                return monitorNeedsTaps();
            }
        }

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
            List<UUID> tapUuids = taps.get().uuids();

            nzyme.getMonitors().updateMonitorFilterInformation(
                    monitor.get().uuid(), tapUuids, filters
            );
        }

        if (req.alertingEnabled() != null) {
            nzyme.getMonitors().setAlerting(List.of(monitor.get()), req.alertingEnabled());
        }

        return Response.ok().build();
    }

    private Response updateConnectMonitor(MonitorEntry monitor, UpdateMonitorRequest req) {
        if (req.filters() != null && !req.filters().isBlank()) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (req.triggerCondition() == null || req.interval() == null || req.lookback() == null
                || req.triggerCondition() < 0 || req.interval() <= 0 || req.lookback() <= 0
                || req.interval() > MonitorDefinitions.MAX_MINUTES || req.lookback() > MonitorDefinitions.MAX_MINUTES) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (!locationExists(req.locationId(), monitor.organizationId(), monitor.tenantId())) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        // Without its definition there is nothing to compare with: the monitor stays what it was unless a value changes.
        boolean changed = !Objects.equals(monitor.triggerCondition(), req.triggerCondition())
                || !Objects.equals(monitor.interval(), req.interval())
                || !Objects.equals(monitor.lookback(), req.lookback());
        boolean customized = nzyme.getMonitors().connect().definitionOf(monitor)
                .map(d -> d.triggerCondition() != req.triggerCondition() || d.interval() != req.interval()
                        || d.lookback() != req.lookback())
                .orElse(changed || Boolean.TRUE.equals(monitor.connectDefaultsCustomized()));

        nzyme.getMonitors().updateConnectMonitorSettings(
                monitor.uuid(), req.locationId(), req.triggerCondition(), req.interval(), req.lookback(), customized);

        if (req.alertingEnabled() != null) {
            nzyme.getMonitors().setAlerting(List.of(monitor), req.alertingEnabled());
        }

        return Response.ok().build();
    }

    @PUT
    @Path("/show/{id}/enabled/{enabled}")
    @Operation(operationId = "setMonitorEnabled", summary = "Enable or disable a monitor",
            description = "A disabled monitor is not evaluated and raises no alerts. It keeps its settings and "
                    + "exclusions. A monitor that is enabled again is not evaluated for the time before it was enabled again. "
                    + "Requires the manage permission of the subsystem the monitor type belongs to.")
    @ApiResponse(responseCode = "200", description = "Monitor enabled or disabled.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The enabled parameter is neither true nor false.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The calling user cannot manage this monitor type.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Monitor not found or not accessible by the calling user.", content = @Content)
    public Response setEnabled(@Parameter(hidden = true) @Context SecurityContext sc,
                               @Parameter(description = "Monitor UUID.") @PathParam("id") UUID uuid,
                               @Parameter(description = "true or false.") @PathParam("enabled") String enabledParam) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        Optional<MonitorEntry> monitor = nzyme.getMonitors().find(uuid);

        if (monitor.isEmpty() || !entityAccessible(user, monitor.get())) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!canManage(user, monitor.get())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (!"true".equals(enabledParam) && !"false".equals(enabledParam)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        nzyme.getMonitors().setMonitorEnabled(uuid, "true".equals(enabledParam));

        return Response.ok().build();
    }

    @PUT
    @Path("/show/{id}/alerting/{enabled}")
    @Operation(operationId = "setMonitorAlerting", summary = "Enable or disable alerting of a monitor",
            description = "A monitor with alerting disabled is evaluated and shows that it triggered, but raises "
                    + "no alerts. An alert it raised before stays until it is resolved or times out. Alerting of "
                    + "a monitor from Nzyme Connect follows its definition until it is set to something else "
                    + "here, and follows it again once it is set back. Requires the manage permission of the "
                    + "subsystem the monitor type belongs to.")
    @ApiResponse(responseCode = "200", description = "Alerting enabled or disabled.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The enabled parameter is neither true nor false.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The calling user cannot manage this monitor type.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Monitor not found or not accessible by the calling user.", content = @Content)
    public Response setAlerting(@Parameter(hidden = true) @Context SecurityContext sc,
                                @Parameter(description = "Monitor UUID.") @PathParam("id") UUID uuid,
                                @Parameter(description = "true or false.") @PathParam("enabled") String enabledParam) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        Optional<MonitorEntry> monitor = nzyme.getMonitors().find(uuid);

        if (monitor.isEmpty() || !entityAccessible(user, monitor.get())) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!canManage(user, monitor.get())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (!"true".equals(enabledParam) && !"false".equals(enabledParam)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        nzyme.getMonitors().setAlerting(List.of(monitor.get()), "true".equals(enabledParam));

        return Response.ok().build();
    }

    @PUT
    @Path("/show/{id}/taps")
    @Operation(operationId = "updateMonitorTaps", summary = "Change the taps of a monitor",
            description = "Sets the taps the monitor counts over and leaves everything else as it is. Omit the tap "
                    + "list for all taps of the tenant, or, as a user who cannot read all of them, the taps the "
                    + "user can read. Requires the manage permission of the subsystem the monitor type belongs to.")
    @ApiResponse(responseCode = "200", description = "Taps changed.", content = @Content)
    @ApiResponse(responseCode = "403", description = "A referenced tap is not accessible or the calling user cannot manage this monitor type.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The monitor would count over no tap.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "Monitor not found or not accessible by the calling user.", content = @Content)
    public Response updateTaps(@Parameter(hidden = true) @Context SecurityContext sc,
                               @Parameter(description = "Monitor UUID.") @PathParam("id") UUID uuid,
                               @RequestBody(description = "The taps of the monitor.", required = true, content = @Content(mediaType = "application/json")) UpdateMonitorTapsRequest req) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        Optional<MonitorEntry> monitor = nzyme.getMonitors().find(uuid);

        if (monitor.isEmpty() || !entityAccessible(user, monitor.get())) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!canManage(user, monitor.get())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        Optional<MonitoredTaps> taps = monitoredTaps(
                user, monitor.get().organizationId(), monitor.get().tenantId(), req == null ? null : req.taps());
        if (taps.isEmpty()) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (countsNothing(taps.get())) {
            return monitorNeedsTaps();
        }

        nzyme.getMonitors().updateMonitorTaps(uuid, taps.get().uuids());

        return Response.ok().build();
    }

    @PUT
    @Path("/organization/{organization_id}/tenant/{tenant_id}/many/{action}")
    @Operation(operationId = "applyToMonitors", summary = "Enable, disable, change alerting of or delete several monitors",
            description = "Applies one action to every monitor in the list that belongs to the tenant. ENABLE "
                    + "only applies to disabled and DISABLE only to enabled monitors. ENABLE_ALERTING and "
                    + "DISABLE_ALERTING only apply to monitors with the other setting. DELETE removes the monitors "
                    + "and their exclusions, except monitors from Nzyme Connect whose definition Nzyme Connect "
                    + "provides. Monitors the action does not apply to and unknown UUIDs are skipped. At most 250 "
                    + "UUIDs per call. Requires the manage permission of the subsystem of every monitor in the "
                    + "list.")
    @ApiResponse(responseCode = "200", description = "Action applied.",
            content = @Content(schema = @Schema(implementation = MonitorsBulkActionResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown action, missing request body or more than 250 UUIDs.", content = @Content)
    @ApiResponse(responseCode = "403", description = "Organization or tenant not accessible by the calling user, or the user cannot manage the monitor type of one of the monitors.", content = @Content)
    public Response applyToMany(@Parameter(hidden = true) @Context SecurityContext sc,
                                @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                @Parameter(description = "ENABLE, DISABLE, ENABLE_ALERTING, DISABLE_ALERTING or DELETE. Case insensitive.") @PathParam("action") String actionParam,
                                @RequestBody(description = "The UUIDs of the monitors.", required = true, content = @Content(mediaType = "application/json")) UUIDListRequest req) {
        AuthenticatedUser user = getAuthenticatedUser(sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (RestHelpers.invalidUuidList(req)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        BulkAction action;
        try {
            action = BulkAction.valueOf(actionParam.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        List<MonitorEntry> monitors = nzyme.getMonitors().findMonitorsOfTenant(req.uuids(), organizationId, tenantId);

        Map<String, MonitorEntry> oneOfEachType = new HashMap<>();
        for (MonitorEntry monitor : monitors) {
            oneOfEachType.putIfAbsent(monitor.type(), monitor);
        }

        if (!oneOfEachType.values().stream().allMatch(monitor -> canManage(user, monitor))) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        int affected = switch (action) {
            case ENABLE -> nzyme.getMonitors().setMonitorsEnabled(uuidsOf(monitors), true);
            case DISABLE -> nzyme.getMonitors().setMonitorsEnabled(uuidsOf(monitors), false);
            case ENABLE_ALERTING -> nzyme.getMonitors().setAlerting(monitors, true);
            case DISABLE_ALERTING -> nzyme.getMonitors().setAlerting(monitors, false);
            case DELETE -> nzyme.getMonitors().deleteMonitors(uuidsOf(monitors.stream()
                    .filter(monitor -> !nzyme.getMonitors().connect().provided(monitor))
                    .toList()));
        };

        return Response.ok(MonitorsBulkActionResponse.create(affected)).build();
    }

    private static List<UUID> uuidsOf(List<MonitorEntry> monitors) {
        return monitors.stream().map(MonitorEntry::uuid).toList();
    }

    @DELETE
    @Path("/show/{id}")
    @Operation(operationId = "deleteMonitor", summary = "Delete a monitor",
            description = "Deletes the monitor and its exclusions. A monitor from Nzyme Connect can only be "
                    + "deleted while Nzyme Connect does not provide its definition. Otherwise it is disabled "
                    + "instead. Requires the manage permission of the subsystem the monitor type belongs to.")
    @ApiResponse(responseCode = "200", description = "Monitor deleted.", content = @Content)
    @ApiResponse(responseCode = "409", description = "Nzyme Connect provides the monitor.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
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

        if (nzyme.getMonitors().connect().provided(monitor.get())) {
            return Response.status(Response.Status.CONFLICT)
                    .entity(ErrorResponse.create("Nzyme Connect provides this monitor. It can be disabled, "
                            + "but not deleted."))
                    .build();
        }

        nzyme.getMonitors().deleteMonitor(uuid);

        return Response.ok().build();
    }

}
