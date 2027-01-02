package app.nzyme.core.rest.resources.monitors;

import org.joda.time.DateTime;
import java.util.stream.Collectors;
import java.util.Set;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.monitors.MonitorEvaluation;
import app.nzyme.core.monitors.MonitorType;
import app.nzyme.core.monitors.connect.MonitorDefinition;
import app.nzyme.core.monitors.connect.UnsupportedMonitorDefinition;
import app.nzyme.core.monitors.connect.MonitorDefinitions;
import app.nzyme.core.monitors.db.MonitorEntry;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.requests.EnableConnectMonitorRequest;
import app.nzyme.core.rest.requests.EnableConnectMonitorsRequest;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.rest.responses.monitors.ConnectMonitorDefinitionMatchesResponse;
import app.nzyme.core.rest.responses.monitors.ConnectMonitorDefinitionResponse;
import app.nzyme.core.rest.responses.monitors.ConnectMonitorDefinitionsResponse;
import app.nzyme.core.rest.responses.monitors.MonitorDetailsResponse;
import app.nzyme.core.rest.responses.monitors.MonitorsBulkActionResponse;
import app.nzyme.core.util.TimeRangeFactory;
import app.nzyme.core.util.filters.FilterMatcher;
import app.nzyme.core.util.filters.FilterParser;
import app.nzyme.core.util.filters.FilterScope;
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
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Path("/api/monitors/connect")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Monitors from Nzyme Connect", description = "Nzyme Connect provides monitor definitions according to "
        + "the level of the cluster. A definition is a ready-made monitor: a monitor type, filters, a trigger "
        + "condition, an interval and a lookback, with a description and guidance on what to do when it triggers. "
        + "No definition does anything until it is enabled for a tenant, which creates a monitor with the source "
        + "CONNECT. That monitor keeps the name, description and filters of its definition and follows changes "
        + "that Nzyme Connect makes to them. Its taps, location, trigger condition, interval and lookback belong "
        + "to the tenant, and what it should not count is set with exclusions. A monitor whose definition the "
        + "cluster no longer gets is not evaluated. Definitions of a monitor type or with filters that this "
        + "version of Nzyme does not have are listed with needs_newer_version set and cannot be enabled. A "
        + "monitor whose definition changed to such a one keeps running with what it last followed.",
        externalDocs = @ExternalDocumentation(description = "Monitors from Nzyme Connect in the Nzyme documentation",
                url = "https://go.nzyme.org/connect-monitors"))
public class ConnectMonitorsResource extends MonitorHandlingResource {

    private static final int MAX_PAGE_SIZE = 250;

    private static final int MATCHES_MINUTES = 24 * 60;
    private static final int MATCHES_TIME_LIMIT_MS = 30_000;

    private enum DefinitionOrder {
        NAME, CATEGORY, TYPE, ENABLED, ALERTING_ENABLED, INTERVAL, ADDED_AT
    }

    private static final Map<String, FilterMatcher.Type> DEFINITION_FILTER_FIELDS = Map.of(
            "name", FilterMatcher.Type.STRING,
            "description", FilterMatcher.Type.STRING,
            "category", FilterMatcher.Type.STRING,
            "type", FilterMatcher.Type.STRING,
            "enabled", FilterMatcher.Type.BOOLEAN,
            "alerting_enabled", FilterMatcher.Type.BOOLEAN,
            "needs_newer_version", FilterMatcher.Type.BOOLEAN,
            "interval", FilterMatcher.Type.NUMBER,
            "lookback", FilterMatcher.Type.NUMBER,
            "trigger_condition", FilterMatcher.Type.NUMBER
    );

    /*
     * With a definition, what Nzyme Connect provides and this node can use. With an unsupported definition, what
     * needs a newer version of Nzyme: it describes the monitor the tenant has of it, which keeps what it last
     * followed, or the definition where the tenant has none. Without both, a monitor that Nzyme Connect does not
     * provide at the moment.
     */
    private record Listed(@Nullable MonitorDefinition definition,
                          @Nullable UnsupportedMonitorDefinition unsupported,
                          @Nullable MonitorEntry monitor) {

        boolean enabled() {
            return monitor != null && monitor.enabled();
        }

        boolean needsNewerVersion() {
            return definition == null && unsupported != null;
        }

        String id() {
            return definition != null ? definition.id() : monitor != null ? monitor.connectId() : unsupported.id();
        }

        String name() {
            return definition != null ? definition.name() : monitor != null ? monitor.name() : unsupported.name();
        }

        @Nullable
        String description() {
            return definition != null ? definition.description()
                    : monitor != null ? monitor.description() : unsupported.description();
        }

        @Nullable
        String category() {
            return definition != null ? definition.category() : unsupported != null ? unsupported.category() : null;
        }

        @Nullable
        String level() {
            return definition != null ? definition.level() : unsupported != null ? unsupported.level() : null;
        }

        String type() {
            return definition != null ? definition.type().name()
                    : monitor != null ? monitor.type() : unsupported.type();
        }

        @Nullable
        String filters() {
            return definition != null ? definition.filters() : monitor != null ? monitor.filters() : null;
        }

        int triggerCondition() {
            return definition != null ? definition.triggerCondition()
                    : monitor != null ? monitor.triggerCondition() : unsupported.triggerCondition();
        }

        int interval() {
            return definition != null ? definition.interval()
                    : monitor != null ? monitor.interval() : unsupported.interval();
        }

        int lookback() {
            return definition != null ? definition.lookback()
                    : monitor != null ? monitor.lookback() : unsupported.lookback();
        }

        boolean alertingEnabled() {
            return monitor != null ? monitor.alertingEnabled()
                    : definition != null ? definition.alertingEnabled() : unsupported.alertingEnabled();
        }

        @Nullable
        DateTime addedAt() {
            return definition != null ? definition.addedAt() : unsupported != null ? unsupported.addedAt() : null;
        }

    }

    @GET
    @Path("/subsystem/{subsystem}/definitions")
    @Operation(operationId = "findConnectMonitorDefinitions", summary = "List monitor definitions of Nzyme Connect",
            description = "Returns the monitor definitions of a subsystem that this node loaded from Nzyme "
                    + "Connect, each with the monitor the tenant has of it, if any. Without Nzyme Connect, or when "
                    + "the cluster does not get monitor definitions, loaded is false and the list is empty. Sorts "
                    + "by name unless you pass a sorting column and direction. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Definitions found.",
            content = @Content(schema = @Schema(implementation = ConnectMonitorDefinitionsResponse.class)))
    @ApiResponse(responseCode = "400", description = "Invalid filters or sorting, page size above 250, or a negative page size or offset.", content = @Content)
    @ApiResponse(responseCode = "403", description = "Organization or tenant not accessible by the calling user.", content = @Content)
    public Response findAllDefinitions(@Parameter(hidden = true) @Context SecurityContext sc,
                                       @Parameter(description = "Subsystem to list definitions of.") @PathParam("subsystem") Subsystem subsystem,
                                       @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                       @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                                       @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder. Fields: name, description, category, type, enabled, alerting_enabled, needs_newer_version, interval, lookback, trigger_condition.") @QueryParam("filters") String filtersParameter,
                                       @Parameter(description = "Sorting column: NAME, CATEGORY, TYPE, ENABLED, ALERTING_ENABLED, INTERVAL or ADDED_AT. Omit to sort by NAME.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                       @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                       @Parameter(description = "Page size. Cannot exceed 250.") @QueryParam("limit") int limit,
                                       @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (limit > MAX_PAGE_SIZE || limit < 0 || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        DefinitionOrder order = DefinitionOrder.NAME;
        OrderDirection direction = OrderDirection.ASC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                order = DefinitionOrder.valueOf(orderColumnParam.toUpperCase());
                direction = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        Optional<MonitorDefinitions> catalog = nzyme.getMonitors().connect().catalog();
        boolean levelVisible = getAuthenticatedUser(sc).isSuperAdministrator();
        Map<String, MonitorEntry> monitors = monitorsOfTenant(organizationId, tenantId);

        List<Listed> provided = catalog.map(c -> c.definitions().stream()
                        .filter(d -> d.type().getSubsystem() == subsystem)
                        .map(d -> new Listed(d, null, monitorOf(d, monitors)))
                        .toList())
                .orElse(List.of());

        Set<UUID> following = provided.stream()
                .filter(entry -> entry.monitor() != null)
                .map(entry -> entry.monitor().uuid())
                .collect(Collectors.toSet());
        Set<String> types = MonitorType.ofSubsystem(subsystem).stream()
                .map(MonitorType::name)
                .collect(Collectors.toSet());

        List<Listed> listed = Lists.newArrayList(provided);
        for (MonitorEntry monitor : monitors.values()) {
            if (types.contains(monitor.type()) && !following.contains(monitor.uuid())) {
                listed.add(new Listed(null,
                        nzyme.getMonitors().connect().unsupportedDefinitionOf(monitor).orElse(null), monitor));
            }
        }

        // A type this version does not have still names its subsystem.
        catalog.ifPresent(c -> c.unsupported().stream()
                .filter(u -> u.type().startsWith(subsystem.name() + "_") && !monitors.containsKey(u.id()))
                .forEach(u -> listed.add(new Listed(null, u, null))));

        List<Listed> matching = Lists.newArrayList();
        try {
            FilterMatcher filters = FilterMatcher.of(parseFilters(filtersParameter, sc), DEFINITION_FILTER_FIELDS);
            filters.prepare(nzyme.getDatabase(), field -> listed.stream()
                    .map(entry -> filterValue(entry, field) instanceof String text ? text : null)
                    .toList());

            for (Listed entry : listed) {
                if (filters.matches(field -> filterValue(entry, field))) {
                    matching.add(entry);
                }
            }
        } catch (IllegalArgumentException e) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Comparator<Listed> byName = Comparator
                .comparing((Listed l) -> l.name().toLowerCase())
                .thenComparing(Listed::id);
        Comparator<Listed> by = switch (order) {
            case NAME -> byName;
            case CATEGORY -> Comparator.comparing((Listed l) -> l.category() == null ? "" : l.category().toLowerCase());
            case TYPE -> Comparator.comparing(Listed::type);
            case ENABLED -> Comparator.comparing(Listed::enabled);
            case ALERTING_ENABLED -> Comparator.comparing(Listed::alertingEnabled);
            case INTERVAL -> Comparator.comparingInt(Listed::interval);
            case ADDED_AT -> Comparator.comparingLong((Listed l) -> l.addedAt() == null ? 0 : l.addedAt().getMillis());
        };
        matching.sort((direction == OrderDirection.DESC ? by.reversed() : by).thenComparing(byName));

        return Response.ok(ConnectMonitorDefinitionsResponse.create(
                nzyme.getMonitors().connect().connectEnabled(),
                catalog.isPresent(),
                levelVisible ? catalog.map(MonitorDefinitions::level).orElse(null) : null,
                catalog.map(MonitorDefinitions::versionHash).orElse(null),
                catalog.isPresent() ? nzyme.getMonitors().connect().loadedAt().orElse(null) : null,
                provided.size(),
                (int) provided.stream().filter(Listed::enabled).count(),
                catalog.map(MonitorDefinitions::skippedDefinitions).orElse(0),
                (int) listed.stream().filter(Listed::needsNewerVersion).count(),
                matching.size(),
                matching.stream().skip(offset).limit(limit)
                        .map(entry -> definitionResponse(entry, levelVisible)).toList()
        )).build();
    }

    @GET
    @Path("/definitions/show/{id}")
    @Operation(operationId = "findConnectMonitorDefinition", summary = "Get a monitor definition of Nzyme Connect",
            description = "A definition that needs a newer version of Nzyme is returned with needs_newer_version "
                    + "set and, where the tenant has no monitor of it, without filters.")
    @ApiResponse(responseCode = "200", description = "Definition found.",
            content = @Content(schema = @Schema(implementation = ConnectMonitorDefinitionResponse.class)))
    @ApiResponse(responseCode = "403", description = "Organization or tenant not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "404", description = "No definition with this ID in the loaded definitions.", content = @Content)
    public Response findDefinition(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "ID of the definition.") @PathParam("id") String id,
                                   @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                   @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        Optional<MonitorDefinitions> catalog = nzyme.getMonitors().connect().catalog();
        Optional<MonitorDefinition> definition = catalog.flatMap(c -> c.definition(id));
        Optional<UnsupportedMonitorDefinition> unsupported = catalog.flatMap(c -> c.unsupportedDefinition(id));
        if (definition.isEmpty() && unsupported.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Map<String, MonitorEntry> monitors = monitorsOfTenant(organizationId, tenantId);
        Listed listed = definition.isPresent()
                ? new Listed(definition.get(), null, monitorOf(definition.get(), monitors))
                : new Listed(null, unsupported.get(), monitors.get(id));

        return Response.ok(definitionResponse(listed, getAuthenticatedUser(sc).isSuperAdministrator())).build();
    }

    @GET
    @Path("/definitions/show/{id}/matches")
    @Operation(operationId = "countConnectMonitorDefinitionMatches", summary = "Count what a monitor definition matches",
            description = "Counts what the filters of the definition match in the last 24 hours at the taps of the "
                    + "tenant that the calling user can access, to judge a monitor before it is enabled. "
                    + "Exclusions are not applied. Requires the manage permission of the subsystem the monitor "
                    + "type belongs to.")
    @ApiResponse(responseCode = "200", description = "Matches counted.",
            content = @Content(schema = @Schema(implementation = ConnectMonitorDefinitionMatchesResponse.class)))
    @ApiResponse(responseCode = "403", description = "Organization or tenant not accessible by the calling user, or the user cannot manage this monitor type.", content = @Content)
    @ApiResponse(responseCode = "404", description = "No definition with this ID in the loaded definitions, or it needs a newer version of Nzyme.", content = @Content)
    public Response countMatches(@Parameter(hidden = true) @Context SecurityContext sc,
                                 @Parameter(description = "ID of the definition.") @PathParam("id") String id,
                                 @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                 @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId) {
        AuthenticatedUser user = getAuthenticatedUser(sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        Optional<MonitorDefinition> definition = nzyme.getMonitors().connect().catalog()
                .flatMap(c -> c.definition(id));
        if (definition.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!userHasWritePermissionsForMonitorType(user, organizationId, definition.get().type())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        Filters filters = FilterParser.parseFiltersQueryParameter(
                definition.get().filters(), FilterScope.tenant(organizationId, tenantId));

        long matches = new MonitorEvaluation(nzyme).countWithin(
                MATCHES_TIME_LIMIT_MS,
                definition.get().type(),
                TimeRangeFactory.relative(MATCHES_MINUTES),
                filters,
                nzyme.getTapManager().allTapUUIDsAccessibleByUser(user, organizationId, tenantId),
                organizationId,
                tenantId
        );

        return Response.ok(ConnectMonitorDefinitionMatchesResponse.create(matches, MATCHES_MINUTES)).build();
    }

    @POST
    @Path("/definitions/show/{id}/enable")
    @Operation(operationId = "enableConnectMonitorDefinition", summary = "Enable the monitor of a monitor definition",
            description = "Creates the monitor of the definition for the tenant, enabled, with the trigger "
                    + "condition, interval and lookback of the definition and without a location. It counts over "
                    + "all taps of the tenant, or, for a user who cannot read all of them, the taps the user can "
                    + "read. If the tenant already has a monitor of the definition, that monitor is enabled and "
                    + "keeps its settings and exclusions. Requires the manage permission of the subsystem the "
                    + "monitor type belongs to.")
    @ApiResponse(responseCode = "200", description = "Monitor enabled.",
            content = @Content(schema = @Schema(implementation = MonitorDetailsResponse.class)))
    @ApiResponse(responseCode = "400", description = "Missing request body, organization or tenant.", content = @Content)
    @ApiResponse(responseCode = "403", description = "Organization or tenant not accessible by the calling user, or the user cannot manage this monitor type.", content = @Content)
    @ApiResponse(responseCode = "404", description = "No definition with this ID in the loaded definitions, or the tenant does not exist.", content = @Content)
    @ApiResponse(responseCode = "409", description = "The tenant has a monitor of another type from an earlier definition with this ID. It has to be deleted first.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "422", description = "The definition needs a newer version of Nzyme, or the monitor would have no tap.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response enable(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "ID of the definition.") @PathParam("id") String id,
                           @RequestBody(description = "The tenant to enable the monitor for.", required = true, content = @Content(mediaType = "application/json")) EnableConnectMonitorRequest req) {
        AuthenticatedUser user = getAuthenticatedUser(sc);

        if (req == null || req.organizationId() == null || req.tenantId() == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (!passedTenantDataAccessible(sc, req.organizationId(), req.tenantId())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        Optional<MonitorDefinitions> catalog = nzyme.getMonitors().connect().catalog();
        Optional<MonitorDefinition> definition = catalog.flatMap(c -> c.definition(id));
        if (definition.isEmpty()) {
            if (catalog.flatMap(c -> c.unsupportedDefinition(id)).isPresent()) {
                return Response.status(422)
                        .entity(ErrorResponse.create("This monitor needs a newer version of Nzyme."))
                        .build();
            }

            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!userHasWritePermissionsForMonitorType(user, req.organizationId(), definition.get().type())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        // A super administrator passes the access check for a tenant that does not exist or is not of the organization.
        if (nzyme.getAuthenticationService().findTenant(req.tenantId())
                .filter(tenant -> tenant.organizationUuid().equals(req.organizationId())).isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<MonitoredTaps> taps = monitoredTaps(user, req.organizationId(), req.tenantId(), null);
        if (taps.isEmpty()) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (countsNothing(taps.get())) {
            return monitorNeedsTaps();
        }

        Optional<MonitorEntry> monitor = nzyme.getMonitors().enableConnectMonitor(
                definition.get(), catalog.get().version(), taps.get().uuids(), req.organizationId(), req.tenantId());
        if (monitor.isEmpty()) {
            return Response.status(Response.Status.CONFLICT)
                    .entity(ErrorResponse.create("A monitor of an earlier version of this definition exists. "
                            + "Delete that monitor to enable this one."))
                    .build();
        }

        return Response.ok(buildMonitorDetails(
                user, monitor.get(), locationNames(req.organizationId(), req.tenantId()))).build();
    }

    @PUT
    @Path("/definitions/many/enable")
    @Operation(operationId = "enableConnectMonitorDefinitions", summary = "Enable the monitors of several monitor definitions",
            description = "Enables the monitor of every definition in the list for the tenant, as the endpoint for "
                    + "one definition does. Definitions whose monitor is enabled already, IDs that are not in the "
                    + "loaded definitions, definitions that need a newer version of Nzyme and definitions the "
                    + "tenant has a monitor of another type of are skipped. "
                    + "At most 250 IDs per call. Requires the manage permission of the subsystem of every "
                    + "definition in the list.")
    @ApiResponse(responseCode = "200", description = "Monitors enabled. The response has the number of monitors that were enabled.",
            content = @Content(schema = @Schema(implementation = MonitorsBulkActionResponse.class)))
    @ApiResponse(responseCode = "400", description = "Missing request body, organization, tenant or IDs, or more than 250 IDs.", content = @Content)
    @ApiResponse(responseCode = "403", description = "Organization or tenant not accessible by the calling user, or the user cannot manage the monitor type of one of the definitions.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The tenant does not exist.", content = @Content)
    public Response enableMany(@Parameter(hidden = true) @Context SecurityContext sc,
                               @RequestBody(description = "The tenant and the IDs of the definitions.", required = true, content = @Content(mediaType = "application/json")) EnableConnectMonitorsRequest req) {
        AuthenticatedUser user = getAuthenticatedUser(sc);

        if (req == null || req.organizationId() == null || req.tenantId() == null || req.ids() == null
                || req.ids().size() > MAX_PAGE_SIZE || req.ids().contains(null)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (!passedTenantDataAccessible(sc, req.organizationId(), req.tenantId())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        Optional<MonitorDefinitions> catalog = nzyme.getMonitors().connect().catalog();
        Map<String, MonitorEntry> monitors = monitorsOfTenant(req.organizationId(), req.tenantId());

        List<MonitorDefinition> listed = Set.copyOf(req.ids()).stream()
                .flatMap(id -> catalog.flatMap(c -> c.definition(id)).stream())
                .toList();

        Set<MonitorType> types = listed.stream().map(MonitorDefinition::type).collect(Collectors.toSet());
        if (!types.stream().allMatch(type -> userHasWritePermissionsForMonitorType(user, req.organizationId(), type))) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (nzyme.getAuthenticationService().findTenant(req.tenantId())
                .filter(tenant -> tenant.organizationUuid().equals(req.organizationId())).isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<MonitorDefinition> definitions = listed.stream()
                .filter(definition -> {
                    MonitorEntry monitor = monitorOf(definition, monitors);
                    return monitor == null || !monitor.enabled();
                })
                .toList();

        if (definitions.isEmpty()) {
            return Response.ok(MonitorsBulkActionResponse.create(0)).build();
        }

        Optional<MonitoredTaps> taps = monitoredTaps(user, req.organizationId(), req.tenantId(), null);
        if (taps.isEmpty()) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        if (countsNothing(taps.get())) {
            return monitorNeedsTaps();
        }

        int enabled = 0;
        for (MonitorDefinition definition : definitions) {
            if (nzyme.getMonitors().enableConnectMonitor(definition, catalog.get().version(), taps.get().uuids(),
                    req.organizationId(), req.tenantId()).isPresent()) {
                enabled++;
            }
        }

        return Response.ok(MonitorsBulkActionResponse.create(enabled)).build();
    }

    private Map<String, MonitorEntry> monitorsOfTenant(UUID organizationId, UUID tenantId) {
        Map<String, MonitorEntry> monitors = new HashMap<>();
        for (MonitorEntry monitor : nzyme.getMonitors().findConnectMonitorsOfTenant(organizationId, tenantId)) {
            monitors.put(monitor.connectId(), monitor);
        }

        return monitors;
    }

    // A monitor of another type is of an earlier definition with the same ID and does not follow this one.
    @Nullable
    private static MonitorEntry monitorOf(MonitorDefinition definition, Map<String, MonitorEntry> monitors) {
        MonitorEntry monitor = monitors.get(definition.id());
        return monitor != null && definition.type().name().equals(monitor.type()) ? monitor : null;
    }

    @Nullable
    private static Object filterValue(Listed entry, String field) {
        return switch (field) {
            case "name" -> entry.name();
            case "description" -> entry.description();
            case "category" -> entry.category();
            case "type" -> entry.type();
            case "enabled" -> entry.enabled();
            case "alerting_enabled" -> entry.alertingEnabled();
            case "needs_newer_version" -> entry.needsNewerVersion();
            case "interval" -> entry.interval();
            case "lookback" -> entry.lookback();
            case "trigger_condition" -> entry.triggerCondition();
            default -> null;
        };
    }

    private ConnectMonitorDefinitionResponse definitionResponse(Listed entry, boolean levelVisible) {
        MonitorDefinition definition = entry.definition();

        return ConnectMonitorDefinitionResponse.create(
                entry.id(),
                entry.name(),
                entry.description(),
                definition == null ? null : definition.guidance(),
                entry.category(),
                levelVisible ? entry.level() : null,
                entry.type(),
                entry.filters(),
                entry.triggerCondition(),
                entry.interval(),
                entry.lookback(),
                entry.alertingEnabled(),
                entry.addedAt(),
                definition != null || entry.unsupported() != null
                        || (entry.monitor() != null && nzyme.getMonitors().connect().provided(entry.monitor())),
                definition != null,
                entry.needsNewerVersion(),
                entry.monitor() == null ? null : entry.monitor().uuid(),
                entry.enabled(),
                entry.monitor() == null ? null : Boolean.TRUE.equals(entry.monitor().alerted()),
                entry.monitor() == null ? null : Boolean.TRUE.equals(entry.monitor().evaluationTimedOut())
        );
    }

}
