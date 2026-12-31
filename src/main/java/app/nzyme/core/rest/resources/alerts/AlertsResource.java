package app.nzyme.core.rest.resources.alerts;

import app.nzyme.core.rest.responses.dot11.fingerprints.FingerprintComparisons;
import app.nzyme.core.rest.responses.dot11.fingerprints.FingerprintComparisonResponse;
import app.nzyme.core.dot11.fingerprints.Fingerprints;
import app.nzyme.core.dot11.fingerprints.FingerprintParameters;
import app.nzyme.core.dot11.db.monitoring.MonitoredSSID;
import app.nzyme.core.dot11.db.monitoring.MonitoredFingerprint;
import app.nzyme.core.dot11.db.monitoring.MonitoredBSSID;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.generic.StringNumberAggregationResult;
import app.nzyme.core.database.generic.TwoColumnHistogramOrderColumn;
import app.nzyme.core.detection.alerts.DetectionAlertService;
import app.nzyme.core.detection.alerts.DetectionType;
import app.nzyme.core.detection.alerts.actions.AlertAction;
import app.nzyme.core.detection.alerts.actions.AlertActions;
import app.nzyme.core.detection.alerts.db.DetectionAlertSearchEntry;
import app.nzyme.core.rest.resources.ethernet.ReconAddressResponses;
import app.nzyme.core.rest.responses.shared.HistogramValueStructureResponse;
import app.nzyme.core.rest.responses.shared.HistogramValueType;
import app.nzyme.core.rest.responses.shared.NumericHistogramResponse;
import app.nzyme.core.rest.responses.shared.TwoColumnTableHistogramResponse;
import app.nzyme.core.rest.responses.shared.TwoColumnTableHistogramValueResponse;
import app.nzyme.core.shared.db.GenericIntegerHistogramEntry;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.FilterMatcher;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.core.ethernet.L4Type;
import app.nzyme.core.detection.alerts.db.DetectionAlertAttributeEntry;
import app.nzyme.core.detection.alerts.db.DetectionAlertEntry;
import app.nzyme.core.detection.alerts.db.DetectionAlertTimelineEntry;
import app.nzyme.core.events.EventEngineImpl;
import app.nzyme.core.events.db.EventActionEntry;
import app.nzyme.core.events.db.SubscriptionEntry;
import app.nzyme.core.events.types.EventActionType;
import app.nzyme.core.events.types.EventType;
import app.nzyme.core.rest.UserAuthenticatedResource;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.requests.DetectionEventSubscriptionRequest;
import app.nzyme.core.rest.requests.UUIDListRequest;
import app.nzyme.core.rest.responses.alerts.*;
import app.nzyme.core.rest.responses.events.SubscriptionDetailsResponse;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.util.Tools;
import app.nzyme.plugin.Subsystem;
import app.nzyme.plugin.rest.security.PermissionLevel;
import app.nzyme.plugin.rest.security.RESTSecured;
import com.google.common.base.Strings;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import io.swagger.v3.oas.annotations.ExternalDocumentation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;
import org.joda.time.Duration;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static app.nzyme.core.rest.RestTools.buildAlertDetailsResponse;

@Path("/api/alerts")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Alerts", description = "Detection alerts are raised by the detection engines of Nzyme. Repeated "
        + "observations of the same condition update one alert instead of creating a new one, and an alert that was "
        + "last seen within the past five minutes counts as active. This group of endpoints lists, resolves and "
        + "deletes alerts and manages which event actions are subscribed to which detection type.",
        externalDocs = @ExternalDocumentation(description = "Alerting in the Nzyme documentation",
                url = "https://go.nzyme.org/detection-alerts"))
public class AlertsResource extends UserAuthenticatedResource {

    private static final Logger LOG = LogManager.getLogger(AlertsResource.class);

    @Inject
    private NzymeNode nzyme;

    @GET
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_view" })
    @Operation(operationId = "findAlerts", summary = "Search alerts of a tenant",
            description = "Returns the alerts of a tenant whose lifetime overlaps the time range and that match "
                    + "the filters, together with the number of matching alerts and how many of them are active. "
                    + "Resolved alerts are included. Each alert carries its status (Active, Inactive or Resolved), "
                    + "the location it was raised at, the address and MAC address of the device it is about when "
                    + "its attributes identify one, and how often it was re-activated after a pause. Something "
                    + "that is observed at several locations is one alert per location. Alerts that could not be "
                    + "placed have no location ID and the location name \"No Location\". Filter fields: status, "
                    + "type, subsystem, location (matches the location name, including \"No Location\"), details, "
                    + "affected_address, affected_mac, attribute (matches the value of any attribute) and "
                    + "reactivations. The page size cannot be larger than 250. Requires the alerts_view feature "
                    + "permission.")
    @ApiResponse(responseCode = "200", description = "Alerts found.",
            content = @Content(schema = @Schema(implementation = DetectionAlertListResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "401", description = "The page size is larger than 250.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response findAll(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                            @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                            @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                            @Parameter(description = "Sorting column. Must be passed together with the sorting direction. One of STATUS, DETAILS, DETECTION_TYPE, SUBSYSTEM, LOCATION, AFFECTED_ADDRESS, AFFECTED_MAC, REACTIVATIONS, CREATED_AT, LAST_SEEN.") @QueryParam("order_column") @Nullable String orderColumnParam,
                            @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                            @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                            @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (limit > 250) {
            LOG.warn("Requested limit larger than 250. Not allowed.");
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }

        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        DetectionAlertService.OrderColumn orderColumn = DetectionAlertService.OrderColumn.LAST_SEEN;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = DetectionAlertService.OrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        DetectionAlertService alerts = nzyme.getDetectionAlertService();

        long total = alerts.countAlerts(organizationId, tenantId, timeRange, filters);
        long totalActive = alerts.countActiveAlerts(organizationId, tenantId, timeRange, filters);

        List<DetectionAlertDetailsResponse> responsesList = Lists.newArrayList();
        for (DetectionAlertSearchEntry entry : alerts.findAlerts(organizationId, tenantId, timeRange, filters,
                orderColumn, orderDirection, limit, offset)) {
            List<DetectionAlertAttributeEntry> attributes = alerts.findAlertAttributes(entry.alert().id());

            responsesList.add(buildAlertDetailsResponse(nzyme, entry.alert(), attributes, entry.locationName(),
                    Math.max(0, entry.reactivations())));
        }

        return Response.ok(DetectionAlertListResponse.create(total, totalActive, responsesList)).build();
    }

    @GET
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_view" })
    @Path("/histograms/active")
    @Operation(operationId = "findActiveAlertsHistogram", summary = "Get active alerts over time",
            description = "Returns how many of the alerts that match the filters were active in each time bucket "
                    + "of the time range, derived from the timeline periods of the alerts. Requires the "
                    + "alerts_view feature permission.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = NumericHistogramResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response activeAlertsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                          @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                          @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                                          @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                          @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Bucketing.BucketingConfiguration bucketing = Bucketing.getConfig(timeRange);
        Filters filters = parseFilters(filtersParameter, sc);

        return histogramResponse(nzyme.getDetectionAlertService()
                .getActiveAlertsHistogram(organizationId, tenantId, timeRange, bucketing, filters), bucketing);
    }

    @GET
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_view" })
    @Path("/histograms/new")
    @Operation(operationId = "findNewAlertsHistogram", summary = "Get new alerts over time",
            description = "Returns how many of the alerts that match the filters were raised for the first time "
                    + "in each time bucket of the time range. Requires the alerts_view feature permission.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = NumericHistogramResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response newAlertsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                       @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                       @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                                       @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                       @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Bucketing.BucketingConfiguration bucketing = Bucketing.getConfig(timeRange);
        Filters filters = parseFilters(filtersParameter, sc);

        return histogramResponse(nzyme.getDetectionAlertService()
                .getNewAlertsHistogram(organizationId, tenantId, timeRange, bucketing, filters), bucketing);
    }

    @GET
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_view" })
    @Path("/histograms/types/top")
    @Operation(operationId = "findTopAlertTypes", summary = "List top alert types",
            description = "Returns the detection types with the most matching alerts in the time range, with the "
                    + "alert count of each. Requires the alerts_view feature permission.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = TwoColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response topTypesHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                      @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                      @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                                      @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                      @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                      @Parameter(description = "Sorting column, KEY or VALUE. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                      @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                      @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                      @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return aggregation(sc, DetectionAlertService.AggregationKey.DETECTION_TYPE, HistogramValueType.GENERIC,
                organizationId, tenantId, timeRangeParameter, filtersParameter, orderColumnParam,
                orderDirectionParam, limit, offset);
    }

    @GET
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_view" })
    @Path("/histograms/subsystems/top")
    @Operation(operationId = "findTopAlertSubsystems", summary = "List top alert subsystems",
            description = "Returns the subsystems with the most matching alerts in the time range, with the alert "
                    + "count of each. Requires the alerts_view feature permission.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = TwoColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response topSubsystemsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                           @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                           @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                                           @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                           @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                           @Parameter(description = "Sorting column, KEY or VALUE. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                           @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                           @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                           @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return aggregation(sc, DetectionAlertService.AggregationKey.SUBSYSTEM, HistogramValueType.GENERIC,
                organizationId, tenantId, timeRangeParameter, filtersParameter, orderColumnParam,
                orderDirectionParam, limit, offset);
    }

    @GET
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_view" })
    @Path("/histograms/locations/top")
    @Operation(operationId = "findTopAlertLocations", summary = "List top alert locations",
            description = "Returns the names of the locations with the most matching alerts in the time range, "
                    + "with the alert count of each. Alerts without a location are counted under \"No Location\". "
                    + "Requires the alerts_view feature permission.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = TwoColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response topLocationsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                          @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                          @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                                          @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                          @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                          @Parameter(description = "Sorting column, KEY or VALUE. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                          @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                          @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                          @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return aggregation(sc, DetectionAlertService.AggregationKey.LOCATION, HistogramValueType.GENERIC,
                organizationId, tenantId, timeRangeParameter, filtersParameter, orderColumnParam,
                orderDirectionParam, limit, offset);
    }

    @GET
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_view" })
    @Path("/histograms/affected/addresses/top")
    @Operation(operationId = "findTopAlertAffectedAddresses", summary = "List top affected addresses",
            description = "Returns the IP addresses that the most matching alerts in the time range are about, "
                    + "with the alert count of each. The address of an alert is taken from its attributes. "
                    + "Requires the alerts_view feature permission.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = TwoColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response topAffectedAddressesHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                                  @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                                  @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                                                  @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                                  @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                                  @Parameter(description = "Sorting column, KEY or VALUE. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                                  @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                                  @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                                  @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return aggregation(sc, DetectionAlertService.AggregationKey.AFFECTED_ADDRESS,
                HistogramValueType.L4_ADDRESS_NO_PORT, organizationId, tenantId, timeRangeParameter,
                filtersParameter, orderColumnParam, orderDirectionParam, limit, offset);
    }

    @GET
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_view" })
    @Path("/histograms/affected/macs/top")
    @Operation(operationId = "findTopAlertAffectedMacs", summary = "List top affected MAC addresses",
            description = "Returns the MAC addresses that the most matching alerts in the time range are about, "
                    + "with the alert count of each. The MAC address of an alert is taken from its attributes. "
                    + "Requires the alerts_view feature permission.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = TwoColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "The sorting column or direction is not valid.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response topAffectedMacsHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                             @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                             @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                                             @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                             @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                             @Parameter(description = "Sorting column, KEY or VALUE. Must be passed together with the sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                             @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                             @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                             @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        return aggregation(sc, DetectionAlertService.AggregationKey.AFFECTED_MAC, HistogramValueType.ETHERNET_MAC,
                organizationId, tenantId, timeRangeParameter, filtersParameter, orderColumnParam,
                orderDirectionParam, limit, offset);
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_manage" })
    @Path("/filtered/resolve")
    @Operation(operationId = "resolveFilteredAlerts", summary = "Mark all matching alerts as resolved",
            description = "Resolves every alert of the tenant whose lifetime overlaps the time range and that "
                    + "matches the filters, not only the alerts of one page. Requires the alerts_manage feature "
                    + "permission.")
    @ApiResponse(responseCode = "200", description = "Matching alerts marked as resolved.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response resolveFiltered(@Parameter(hidden = true) @Context SecurityContext sc,
                                    @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                    @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                                    @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                    @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        nzyme.getDetectionAlertService().markAlertsAsResolved(organizationId, tenantId,
                parseTimeRangeQueryParameter(timeRangeParameter), parseFilters(filtersParameter, sc));

        return Response.ok().build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_manage" })
    @Path("/filtered/delete")
    @Operation(operationId = "deleteFilteredAlerts", summary = "Delete all matching alerts",
            description = "Deletes every alert of the tenant whose lifetime overlaps the time range and that "
                    + "matches the filters, not only the alerts of one page. Requires the alerts_manage feature "
                    + "permission.")
    @ApiResponse(responseCode = "200", description = "Matching alerts deleted.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response deleteFiltered(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                   @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId,
                                   @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                   @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        nzyme.getDetectionAlertService().deleteAlerts(organizationId, tenantId,
                parseTimeRangeQueryParameter(timeRangeParameter), parseFilters(filtersParameter, sc));

        return Response.ok().build();
    }

    private Response histogramResponse(List<GenericIntegerHistogramEntry> entries,
                                       Bucketing.BucketingConfiguration bucketing) {
        Map<DateTime, Integer> buckets = Maps.newHashMap();
        for (GenericIntegerHistogramEntry bucket : entries) {
            buckets.put(bucket.bucket(), bucket.value());
        }

        return Response.ok(NumericHistogramResponse.create(buckets, bucketing.bucketSizeMs())).build();
    }

    private Response aggregation(SecurityContext sc,
                                 DetectionAlertService.AggregationKey key,
                                 HistogramValueType valueType,
                                 UUID organizationId,
                                 UUID tenantId,
                                 String timeRangeParameter,
                                 String filtersParameter,
                                 String orderColumnParam,
                                 String orderDirectionParam,
                                 int limit,
                                 int offset) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        TwoColumnHistogramOrderColumn orderColumn = TwoColumnHistogramOrderColumn.VALUE;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = TwoColumnHistogramOrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        DetectionAlertService alerts = nzyme.getDetectionAlertService();
        ReconAddressResponses addresses = new ReconAddressResponses(nzyme);

        long count = alerts.countAggregationKeys(key, organizationId, tenantId, timeRange, filters);

        List<TwoColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (StringNumberAggregationResult x : alerts.aggregate(key, organizationId, tenantId, timeRange, filters,
                orderColumn, orderDirection, limit, offset)) {
            HistogramValueStructureResponse keyValue;
            switch (valueType) {
                case L4_ADDRESS_NO_PORT -> keyValue = HistogramValueStructureResponse.create(
                        addresses.addressResponse(x.key(), null, null, L4Type.TCP, organizationId, tenantId),
                        valueType, null);
                case ETHERNET_MAC -> keyValue = HistogramValueStructureResponse.create(
                        x.key(), valueType, addresses.macResponse(x.key(), organizationId, tenantId));
                default -> keyValue = HistogramValueStructureResponse.create(x.key(), valueType, null);
            }

            values.add(TwoColumnTableHistogramValueResponse.create(
                    keyValue,
                    HistogramValueStructureResponse.create(x.value(), HistogramValueType.INTEGER, null)
            ));
        }

        return Response.ok(TwoColumnTableHistogramResponse.create(count, true, values)).build();
    }

    private Optional<DetectionAlertEntry> findAlertOfSelectedTenant(AuthenticatedUser user, UUID uuid) {
        Optional<SelectedTenant> selected = selectedTenant();

        return nzyme.getDetectionAlertService().findAlert(uuid, user.getOrganizationId(), user.getTenantId())
                .filter(alert -> selected.isEmpty()
                        || (selected.get().organizationId().equals(alert.organizationId())
                        && selected.get().tenantId().equals(alert.tenantId())));
    }

    @GET
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_view" })
    @Path("/show/{uuid}")
    @Operation(operationId = "findAlert", summary = "Get an alert",
            description = "Returns the alert with all attributes the detection method recorded. Only alerts of "
                    + "the tenant of the calling user are visible. Requires the alerts_view feature permission.")
    @ApiResponse(responseCode = "200", description = "Alert found.",
            content = @Content(schema = @Schema(implementation = DetectionAlertDetailsResponse.class)))
    @ApiResponse(responseCode = "404", description = "Alert not found or not accessible by the calling user.", content = @Content)
    public Response findOne(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Alert UUID.") @PathParam("uuid") UUID uuid) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        Optional<DetectionAlertEntry> alert = findAlertOfSelectedTenant(authenticatedUser, uuid);

        if (alert.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<DetectionAlertAttributeEntry> attributes = nzyme.getDetectionAlertService()
                .findAlertAttributes(alert.get().id());

        return Response.ok(buildAlertDetailsResponse(nzyme, alert.get(), attributes)).build();
    }


    @GET
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_view" })
    @Path("/show/{uuid}/dot11/fingerprints/comparison")
    @Operation(operationId = "findAlertFingerprintComparison", summary = "Compare the fingerprints of an unexpected fingerprint alert",
            description = "Returns how the fingerprint that raised an unexpected fingerprint alert of a monitored WiFi "
                    + "network differs from the closest expected fingerprint: every parameter both are built from, "
                    + "whether it differs, the decoded fields that differ, and for every resolution whether the two "
                    + "are the same fingerprint at it. The parameters of the expected fingerprint are those stored "
                    + "with the monitored network. The parameters of the observed fingerprint are those any tap of "
                    + "the tenant of the alert reported, whichever taps the calling user has access to. They are "
                    + "removed with the recorded WiFi data, so an old alert may have none. "
                    + "Requires the alerts_view feature permission.")
    @ApiResponse(responseCode = "200", description = "Comparison returned. It holds no parameters unless the parameters of both fingerprints are known.",
            content = @Content(schema = @Schema(implementation = FingerprintComparisonResponse.class)))
    @ApiResponse(responseCode = "404", description = "Alert not found, not accessible by the calling user, not an "
            + "unexpected fingerprint alert, or raised without a closest expected fingerprint.", content = @Content)
    public Response fingerprintComparison(@Parameter(hidden = true) @Context SecurityContext sc,
                                          @Parameter(description = "Alert UUID.") @PathParam("uuid") UUID uuid) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        Optional<DetectionAlertEntry> alert = findAlertOfSelectedTenant(authenticatedUser, uuid);

        if (alert.isEmpty() || !DetectionType.DOT11_MONITOR_FINGERPRINT.name().equals(alert.get().detectionType())) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Map<String, String> attributes = Maps.newHashMap();
        for (DetectionAlertAttributeEntry attribute : nzyme.getDetectionAlertService().findAlertAttributes(alert.get().id())) {
            attributes.put(attribute.key(), attribute.value());
        }

        String observed = attributes.get("fingerprint");
        String expected = attributes.get("closest_expected_fingerprint");
        if (!FingerprintParameters.isFingerprint(observed) || !FingerprintParameters.isFingerprint(expected)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Fingerprints fingerprints = nzyme.getDot11().fingerprints();
        Map<String, FingerprintParameters> reported = fingerprints.findParameters(
                List.of(observed, expected),
                nzyme.getTapManager().findAllTapUuidsIncludingDeleted(alert.get().organizationId(), alert.get().tenantId())
        );

        FingerprintParameters observedParameters = reported.get(observed);
        FingerprintParameters expectedParameters = reported.get(expected);

        // What is stored with the monitored network does not go away with the recorded WiFi data.
        Optional<MonitoredSSID> network = alert.get().dot11MonitoredNetworkId() == null
                ? Optional.empty() : nzyme.getDot11().findMonitoredSSID(alert.get().dot11MonitoredNetworkId());
        if (network.isPresent() && network.get().organizationId().equals(alert.get().organizationId())
                && network.get().tenantId().equals(alert.get().tenantId())) {
            for (MonitoredBSSID bssid : nzyme.getDot11().findMonitoredBSSIDsOfMonitoredNetwork(network.get().id())) {
                if (!bssid.bssid().equals(attributes.get("bssid"))) {
                    continue;
                }

                for (MonitoredFingerprint fingerprint : nzyme.getDot11().findMonitoredFingerprintsOfMonitoredBSSID(bssid.id())) {
                    if (fingerprint.fingerprint().equals(expected)) {
                        expectedParameters = fingerprints.parseStoredParameters(expected, fingerprint.parameters())
                                .orElse(expectedParameters);
                    }
                }
            }
        }

        if (observedParameters == null || expectedParameters == null) {
            return Response.ok(FingerprintComparisons.unknown(
                    expected, observed, expectedParameters != null, observedParameters != null
            )).build();
        }

        return Response.ok(FingerprintComparisons.between(expectedParameters, observedParameters)).build();
    }

    @GET
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_view" })
    @Path("/show/{uuid}/timeline")
    @Operation(operationId = "findAlertTimeline", summary = "List timeline of an alert",
            description = "Returns the periods in which this alert was seen, most recent period first, with the "
                    + "duration of each period. A new timeline entry is added whenever the alert is re-triggered "
                    + "after a pause. Requires the alerts_view feature permission.")
    @ApiResponse(responseCode = "200", description = "Timeline found.",
            content = @Content(schema = @Schema(implementation = DetectionAlertTimelineListResponse.class)))
    @ApiResponse(responseCode = "404", description = "Alert not found or not accessible by the calling user.", content = @Content)
    public Response findTimeline(@Parameter(hidden = true) @Context SecurityContext sc,
                                 @Parameter(description = "Alert UUID.") @PathParam("uuid") UUID uuid,
                                 @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                 @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        Optional<DetectionAlertEntry> alert = findAlertOfSelectedTenant(authenticatedUser, uuid);

        if (alert.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<DetectionAlertTimelineDetailsResponse> entries = Lists.newArrayList();
        for (DetectionAlertTimelineEntry timelineEntry : nzyme.getDetectionAlertService()
                .findAlertTimeline(alert.get().id(), limit, offset)) {
            Duration duration = new Duration(timelineEntry.seenFrom(), timelineEntry.seenTo());

            entries.add(DetectionAlertTimelineDetailsResponse.create(
                    timelineEntry.seenFrom(),
                    timelineEntry.seenTo(),
                    duration.getStandardSeconds(),
                    Tools.durationToHumanReadable(duration)
            ));
        }

        long total = nzyme.getDetectionAlertService().countAlertTimelineEntries(alert.get().id());

        return Response.ok(DetectionAlertTimelineListResponse.create(total, entries)).build();
    }

    @GET
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_view" })
    @Path("/show/{uuid}/actions")
    @Operation(operationId = "findAlertActions", summary = "List actions for an alert",
            description = "Returns what the calling user can do about the cause of this alert, like adding an "
                    + "unexpected fingerprint to the monitored network, approving an SSID or creating an exclusion. "
                    + "Each action names its type and the identifiers of what it would change, and is executed with "
                    + "the endpoint of the feature it belongs to. Actions that require a feature permission the "
                    + "calling user does not have are left out, and done is true if the change is already in place. "
                    + "The action that adds an unexpected BSSID carries the fingerprints the BSSID advertised in "
                    + "the last 24 hours on taps the calling user can access, limited to "
                    + AlertActions.MAX_FINGERPRINTS_WITH_BSSID + ". Its target field fingerprints_limited is true "
                    + "if there were more. "
                    + "Requires the alerts_view feature permission.")
    @ApiResponse(responseCode = "200", description = "Actions found.",
            content = @Content(schema = @Schema(implementation = DetectionAlertActionListResponse.class)))
    @ApiResponse(responseCode = "404", description = "Alert not found or not accessible by the calling user.", content = @Content)
    public Response findActions(@Parameter(hidden = true) @Context SecurityContext sc,
                                @Parameter(description = "Alert UUID.") @PathParam("uuid") UUID uuid) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        Optional<DetectionAlertEntry> alert = findAlertOfSelectedTenant(authenticatedUser, uuid);

        if (alert.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Map<String, String> attributes = Maps.newHashMap();
        for (DetectionAlertAttributeEntry attribute : nzyme.getDetectionAlertService()
                .findAlertAttributes(alert.get().id())) {
            attributes.put(attribute.key(), attribute.value());
        }

        List<DetectionAlertActionResponse> actions = Lists.newArrayList();
        for (AlertAction action : new AlertActions(nzyme).resolve(alert.get(), attributes, authenticatedUser)) {
            actions.add(DetectionAlertActionResponse.create(action.type().name(), action.done(), action.target()));
        }

        return Response.ok(DetectionAlertActionListResponse.create(actions)).build();
    }

    @DELETE
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_manage" })
    @Path("/show/{uuid}")
    @Operation(operationId = "deleteAlert", summary = "Delete an alert",
            description = "Deletes the alert and its timeline from the database. If the underlying condition still "
                    + "exists, the next detection run creates a new alert, which triggers a new event and all "
                    + "subscribed event actions. Requires the alerts_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Alert deleted.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Alert not found or not accessible by the calling user.", content = @Content)
    public Response delete(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Alert UUID.") @PathParam("uuid") UUID uuid) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        Optional<DetectionAlertEntry> alert = findAlertOfSelectedTenant(authenticatedUser, uuid);

        if (alert.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        nzyme.getDetectionAlertService().delete(uuid);

        return Response.ok().build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_manage" })
    @Path("/show/{uuid}/resolve")
    @Operation(operationId = "resolveAlert", summary = "Mark an alert as resolved",
            description = "A resolved alert stays in the list but immediately stops counting as active. If the "
                    + "underlying condition still exists, the next detection run re-triggers the alert. Requires "
                    + "the alerts_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Alert marked as resolved.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Alert not found or not accessible by the calling user.", content = @Content)
    public Response markAsResolved(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Alert UUID.") @PathParam("uuid") UUID uuid) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        Optional<DetectionAlertEntry> alert = findAlertOfSelectedTenant(authenticatedUser, uuid);

        if (alert.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        nzyme.getDetectionAlertService().markAlertAsResolved(uuid);

        return Response.ok().build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_manage" })
    @Path("/many/resolve")
    @Operation(operationId = "resolveAlerts", summary = "Mark multiple alerts as resolved",
            description = "Resolves every alert in the list. Processing stops at the first alert that does not "
                    + "exist or is not accessible, so earlier alerts in the list may already be resolved when this "
                    + "happens. Requires the alerts_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "All alerts marked as resolved.", content = @Content)
    @ApiResponse(responseCode = "404", description = "One of the alerts was not found or is not accessible by the calling user.", content = @Content)
    public Response markListAsResolved(@Parameter(hidden = true) @Context SecurityContext sc,
                                       @RequestBody(description = "The UUIDs of the alerts to resolve.", required = true, content = @Content(mediaType = "application/json")) UUIDListRequest uuids) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        for (UUID uuid : uuids.uuids()) {
            Optional<DetectionAlertEntry> alert = findAlertOfSelectedTenant(authenticatedUser, uuid);

            if (alert.isEmpty()) {
                return Response.status(Response.Status.NOT_FOUND).build();
            }

            nzyme.getDetectionAlertService().markAlertAsResolved(uuid);
        }

        return Response.ok().build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "alerts_manage" })
    @Path("/many/delete")
    @Operation(operationId = "deleteAlerts", summary = "Delete multiple alerts",
            description = "Deletes every alert in the list. Processing stops at the first alert that does not "
                    + "exist or is not accessible, so earlier alerts in the list may already be deleted when this "
                    + "happens. Requires the alerts_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "All alerts deleted.", content = @Content)
    @ApiResponse(responseCode = "404", description = "One of the alerts was not found or is not accessible by the calling user.", content = @Content)
    public Response deleteList(@Parameter(hidden = true) @Context SecurityContext sc,
                               @RequestBody(description = "The UUIDs of the alerts to delete.", required = true, content = @Content(mediaType = "application/json")) UUIDListRequest uuids) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        for (UUID uuid : uuids.uuids()) {
            Optional<DetectionAlertEntry> alert = findAlertOfSelectedTenant(authenticatedUser, uuid);

            if (alert.isEmpty()) {
                return Response.status(Response.Status.NOT_FOUND).build();
            }

            nzyme.getDetectionAlertService().delete(uuid);
        }

        return Response.ok().build();
    }

    @GET
    @RESTSecured(value = PermissionLevel.ORGADMINISTRATOR)
    @Path("/detections/types")
    @Operation(operationId = "findAlertTypes", summary = "List detection types",
            description = "Returns all detection types Nzyme can raise alerts for, together with the event action "
                    + "subscriptions of the organization for each type. The wildcard type is left out of the list "
                    + "and has its own endpoints. Super administrators have to pass an organization, for all other "
                    + "users the organization of the calling user is used. The subscriptions filter and sorting "
                    + "column are the number of subscriptions of a type. Results are paginated. Requires "
                    + "organization administrator permissions.")
    @ApiResponse(responseCode = "200", description = "Detection types found.",
            content = @Content(schema = @Schema(implementation = DetectionAlertTypeListResponse.class)))
    @ApiResponse(responseCode = "400", description = "A super administrator did not pass an organization, the subsystem is unknown, the filters or the sorting are invalid, or the page size or offset is negative.", content = @Content)
    public Response findAllDetectionTypes(@Parameter(hidden = true) @Context SecurityContext sc,
                                          @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                          @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                          @Parameter(description = "Organization UUID. Required for super administrators.") @QueryParam("organization_uuid") @NotNull UUID filterOrganizationId,
                                          @Parameter(description = "Name of a subsystem to filter by. Omit for all subsystems.") @QueryParam("filter_subsystem") @Nullable String filterSubsystem,
                                          @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder. Fields: name, subsystem, subscriptions.") @QueryParam("filters") @Nullable String filtersParameter,
                                          @Parameter(description = "Sorting column: NAME, SUBSYSTEM or SUBSCRIPTIONS. Omit to keep the order of the detection types.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                          @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        if (limit < 0 || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        UUID organizationId;
        if (authenticatedUser.isSuperAdministrator()) {
            if (filterOrganizationId != null) {
                organizationId = filterOrganizationId;
            } else {
                // Super admins have to select an org.
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        } else {
            organizationId = authenticatedUser.getOrganizationId();
        }

        // Filters.
        Subsystem subsystem = null;
        if (!Strings.isNullOrEmpty(filterSubsystem)) {
            try {
                subsystem = Subsystem.valueOf(filterSubsystem.toUpperCase());
            } catch(IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        DetectionTypeOrder order = null;
        OrderDirection direction = OrderDirection.ASC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                order = DetectionTypeOrder.valueOf(orderColumnParam.toUpperCase());
                direction = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        EventEngineImpl eventEngine = (EventEngineImpl) nzyme.getEventEngine();
        Map<String, Long> subscriptionCounts = eventEngine.countSubscriptions(organizationId, EventType.DETECTION);

        List<DetectionType> all = nzyme.getDetectionAlertService()
                .findAllDetectionTypes(subsystem, Integer.MAX_VALUE, 0).stream()
                .filter(type -> !type.equals(DetectionType.WILDCARD))
                .toList();

        List<DetectionType> types = Lists.newArrayList();
        try {
            FilterMatcher filters = FilterMatcher.of(parseFilters(filtersParameter, sc), DETECTION_TYPE_FILTER_FIELDS);
            filters.prepare(nzyme.getDatabase(), field -> all.stream()
                    .map(type -> detectionTypeFilterValue(type, field, subscriptionCounts) instanceof String text
                            ? text : null)
                    .toList());

            for (DetectionType type : all) {
                if (filters.matches(field -> detectionTypeFilterValue(type, field, subscriptionCounts))) {
                    types.add(type);
                }
            }
        } catch (IllegalArgumentException e) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (order != null) {
            Comparator<DetectionType> byName = Comparator
                    .comparing((DetectionType type) -> type.getTitle().toLowerCase())
                    .thenComparing(DetectionType::name);
            Comparator<DetectionType> by = switch (order) {
                case NAME -> byName;
                case SUBSYSTEM -> Comparator.comparing((DetectionType type) -> type.getSubsystem().name());
                case SUBSCRIPTIONS -> Comparator.comparingLong(
                        (DetectionType type) -> subscriptionCounts.getOrDefault(type.name(), 0L));
            };
            types.sort((direction == OrderDirection.DESC ? by.reversed() : by).thenComparing(byName));
        }

        List<DetectionAlertTypeDetailsResponse> typesList = Lists.newArrayList();
        for (DetectionType type : types.stream().skip(offset).limit(limit).toList()) {
            List<SubscriptionDetailsResponse> subscriptions = Lists.newArrayList();
            for (SubscriptionEntry sub : eventEngine
                    .findAllActionsOfSubscription(organizationId, EventType.DETECTION, type.name())) {
                eventEngine.findEventAction(sub.actionId()).ifPresent(eventActionEntry ->
                        subscriptions.add(buildSubscriptionDetailsResponse(sub, eventActionEntry))
                );
            }

            typesList.add(DetectionAlertTypeDetailsResponse.create(
                    type.name(),
                    type.getTitle(),
                    type.getSubsystem().name(),
                    subscriptions
            ));
        }

        return Response.ok(DetectionAlertTypeListResponse.create(types.size(), typesList)).build();
    }

    private enum DetectionTypeOrder {
        NAME, SUBSYSTEM, SUBSCRIPTIONS
    }

    private static final Map<String, FilterMatcher.Type> DETECTION_TYPE_FILTER_FIELDS = Map.of(
            "name", FilterMatcher.Type.STRING,
            "subsystem", FilterMatcher.Type.STRING,
            "subscriptions", FilterMatcher.Type.NUMBER
    );

    @Nullable
    private static Object detectionTypeFilterValue(DetectionType type, String field, Map<String, Long> subscriptions) {
        return switch (field) {
            case "name" -> type.getTitle();
            case "subsystem" -> type.getSubsystem().name();
            case "subscriptions" -> subscriptions.getOrDefault(type.name(), 0L);
            default -> null;
        };
    }

    @GET
    @RESTSecured(value = PermissionLevel.ORGADMINISTRATOR)
    @Path("/detections/subscriptions/wildcard")
    @Operation(operationId = "findAlertWildcardSubscriptions", summary = "List wildcard subscriptions",
            description = "Returns the event actions that are subscribed to the wildcard detection type of an "
                    + "organization, which runs them for every type of detection event. Super administrators have "
                    + "to pass an organization, for all other users the organization of the calling user is used. "
                    + "Requires organization administrator permissions.",
            externalDocs = @ExternalDocumentation(description = "Subscriptions and actions in the Nzyme documentation",
                    url = "https://go.nzyme.org/detection-alerts-subscriptions"))
    @ApiResponse(responseCode = "200", description = "Subscriptions found.",
            content = @Content(array = @ArraySchema(
                    schema = @Schema(implementation = SubscriptionDetailsResponse.class))))
    @ApiResponse(responseCode = "400", description = "A super administrator did not pass an organization.", content = @Content)
    public Response findAllWildcardSubscription(@Parameter(hidden = true) @Context SecurityContext sc,
                                                @Parameter(description = "Organization UUID. Required for super administrators.") @QueryParam("organization_uuid") @NotNull UUID filterOrganizationId) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        UUID organizationId;
        if (authenticatedUser.isSuperAdministrator()) {
            if (filterOrganizationId != null) {
                organizationId = filterOrganizationId;
            } else {
                // Super admins have to select an org.
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        } else {
            organizationId = authenticatedUser.getOrganizationId();
        }

        EventEngineImpl eventEngine = (EventEngineImpl) nzyme.getEventEngine();
        List<SubscriptionDetailsResponse> subscriptions = Lists.newArrayList();
        for (SubscriptionEntry sub : eventEngine.findAllActionsOfSubscription(
                organizationId, EventType.DETECTION, EventEngineImpl.WILDCARD_REFERENCE)) {
            eventEngine.findEventAction(sub.actionId()).ifPresent(eventActionEntry ->
                    subscriptions.add(buildSubscriptionDetailsResponse(sub, eventActionEntry))
            );
        }

        return Response.ok(subscriptions).build();
    }

    @POST
    @RESTSecured(value = PermissionLevel.ORGADMINISTRATOR)
    @Path("/detections/subscriptions/wildcard")
    @Operation(operationId = "createAlertWildcardSubscription", summary = "Subscribe an action to all detection types",
            description = "Subscribes an event action to the wildcard detection type, so the action runs for every "
                    + "type of detection event of the organization. The same action can only be subscribed once. "
                    + "Requires organization administrator permissions.",
            externalDocs = @ExternalDocumentation(description = "Subscriptions and actions in the Nzyme documentation",
                    url = "https://go.nzyme.org/detection-alerts-subscriptions"))
    @ApiResponse(responseCode = "200", description = "Action subscribed.", content = @Content)
    @ApiResponse(responseCode = "401", description = "The action is already subscribed.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = "The calling user cannot administer the organization in the request, "
            + "or the action is a system action or belongs to another organization. The latter case carries an error message.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "Event action not found.", content = @Content)
    public Response subscribeWildcardAction(@Parameter(hidden = true) @Context SecurityContext sc,
                                            @RequestBody(description = "The event action and the organization to subscribe it for.", required = true, content = @Content(mediaType = "application/json")) @Valid DetectionEventSubscriptionRequest req) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        if (!authenticatedUser.isSuperAdministrator()
                && !req.organizationId().equals(authenticatedUser.getOrganizationId())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        EventEngineImpl eventEngine = ((EventEngineImpl) nzyme.getEventEngine());

        // Pull action.
        Optional<EventActionEntry> action = eventEngine.findEventAction(req.actionId());

        if (action.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        // Only actions of the same organization can be subscribed to detection events. System actions cannot.
        if (action.get().organizationId() == null || !action.get().organizationId().equals(req.organizationId())) {
            return Response
                    .status(Response.Status.FORBIDDEN)
                    .entity(ErrorResponse.create("Only event actions of the same organization can be subscribed to detection events."))
                    .build();
        }

        // Check if this event already has this action ID subscribed to it.
        for (SubscriptionEntry sub : eventEngine.findAllActionsOfSubscription(
                req.organizationId(), EventType.DETECTION, EventEngineImpl.WILDCARD_REFERENCE)) {
            if (sub.actionId().equals(action.get().uuid())) {
                return Response
                        .status(Response.Status.UNAUTHORIZED)
                        .entity(ErrorResponse.create("Action is already subscribed."))
                        .build();
            }
        }

        eventEngine.subscribeActionToEvent(
                req.organizationId(), EventType.DETECTION, EventEngineImpl.WILDCARD_REFERENCE, action.get().uuid());

        return Response.ok().build();
    }

    @DELETE
    @RESTSecured(value = PermissionLevel.ORGADMINISTRATOR)
    @Path("/detections/subscriptions/wildcard/show/{subscriptionId}")
    @Operation(operationId = "deleteAlertWildcardSubscription", summary = "Delete a wildcard subscription",
            description = "Removes the subscription of an event action to the wildcard detection type of the "
                    + "organization. Requires organization administrator permissions.",
            externalDocs = @ExternalDocumentation(description = "Subscriptions and actions in the Nzyme documentation",
                    url = "https://go.nzyme.org/detection-alerts-subscriptions"))
    @ApiResponse(responseCode = "200", description = "Subscription deleted.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The subscribed action does not belong to an organization the calling user can administer.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Subscription or the event action behind it not found.", content = @Content)
    public Response unsubscribeWildcardAction(@Parameter(hidden = true) @Context SecurityContext sc,
                                              @Parameter(description = "Subscription UUID.") @PathParam("subscriptionId") @NotNull UUID subscriptionId) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        EventEngineImpl eventEngine = ((EventEngineImpl) nzyme.getEventEngine());

        // Fetch action UUID from subscription.
        Optional<UUID> actionUuid = eventEngine.findActionOfSubscription(subscriptionId);

        if (actionUuid.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        // Fetch action.
        Optional<EventActionEntry> action = eventEngine.findEventAction(actionUuid.get());

        if (action.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        // Check if superadmin or event is subscription of org.
        if (!authenticatedUser.isSuperAdministrator()) {
            if (action.get().organizationId() == null
                    || !(action.get().organizationId().equals(authenticatedUser.getOrganizationId()))) {
                return Response.status(Response.Status.FORBIDDEN).build();
            }
        }

        // Delete subscription.
        eventEngine.unsubscribeActionFromEvent(subscriptionId);

        return Response.ok().build();
    }

    @GET
    @RESTSecured(value = PermissionLevel.ORGADMINISTRATOR)
    @Path("/detections/types/show/{name}")
    @Operation(operationId = "findAlertType", summary = "Get a detection type",
            description = "Returns the detection type with the event action subscriptions of the organization for "
                    + "it. Super administrators have to pass an organization, for all other users the organization "
                    + "of the calling user is used. Requires organization administrator permissions.")
    @ApiResponse(responseCode = "200", description = "Detection type found.",
            content = @Content(schema = @Schema(implementation = DetectionAlertTypeDetailsResponse.class)))
    @ApiResponse(responseCode = "400", description = "A super administrator did not pass an organization.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Detection type not found.", content = @Content)
    public Response findDetectionType(@Parameter(hidden = true) @Context SecurityContext sc,
                                      @Parameter(description = "Organization UUID. Required for super administrators.") @QueryParam("organization_uuid") @NotNull UUID filterOrganizationId,
                                      @Parameter(description = "Name of the detection type.") @PathParam("name") @NotEmpty String name) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        UUID organizationId;
        if (authenticatedUser.isSuperAdministrator()) {
            if (filterOrganizationId != null) {
                organizationId = filterOrganizationId;
            } else {
                // Super admins have to select an org.
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        } else {
            organizationId = authenticatedUser.getOrganizationId();
        }

        DetectionType requestedType = null;
        for (DetectionType type : nzyme.getDetectionAlertService().findAllDetectionTypes(null, Integer.MAX_VALUE, 0)) {
            if (type.name().equals(name.toUpperCase())) {
                requestedType = type;
            }
        }

        if (requestedType == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        EventEngineImpl eventEngine = (EventEngineImpl) nzyme.getEventEngine();
        List<SubscriptionDetailsResponse> subscriptions = Lists.newArrayList();
        for (SubscriptionEntry sub : eventEngine
                .findAllActionsOfSubscription(organizationId, EventType.DETECTION, requestedType.name())) {
            eventEngine.findEventAction(sub.actionId()).ifPresent(eventActionEntry ->
                    subscriptions.add(buildSubscriptionDetailsResponse(sub, eventActionEntry))
            );
        }

        return Response.ok(
                DetectionAlertTypeDetailsResponse.create(
                    requestedType.name(),
                    requestedType.getTitle(),
                    requestedType.getSubsystem().name(),
                    subscriptions
                )
        ).build();
    }

    @POST
    @RESTSecured(value = PermissionLevel.ORGADMINISTRATOR)
    @Path("/detections/types/show/{detectionTypeName}/subscriptions")
    @Operation(operationId = "createAlertTypeSubscription", summary = "Subscribe an action to a detection type",
            description = "Subscribes an event action to this detection type, so the action runs whenever a "
                    + "detection event of this type is raised for the organization. The same action can only be "
                    + "subscribed once per type. Requires organization administrator permissions.",
            externalDocs = @ExternalDocumentation(description = "Subscriptions and actions in the Nzyme documentation",
                    url = "https://go.nzyme.org/detection-alerts-subscriptions"))
    @ApiResponse(responseCode = "200", description = "Action subscribed.", content = @Content)
    @ApiResponse(responseCode = "401", description = "The action is already subscribed to this detection type.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "403", description = "The calling user cannot administer the organization in the request, "
            + "or the action is a system action or belongs to another organization. The latter case carries an error message.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "Detection type or event action not found.", content = @Content)
    public Response subscribeActionToDetectionEvent(@Parameter(hidden = true) @Context SecurityContext sc,
                                                    @Parameter(description = "Name of the detection type.") @PathParam("detectionTypeName") @NotEmpty String detectionTypeName,
                                                    @RequestBody(description = "The event action and the organization to subscribe it for.", required = true, content = @Content(mediaType = "application/json")) @Valid DetectionEventSubscriptionRequest req) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        if (!authenticatedUser.isSuperAdministrator()
                && !req.organizationId().equals(authenticatedUser.getOrganizationId())) {
            return Response.status(Response.Status.FORBIDDEN).build();
        }

        DetectionType detectionType;
        try {
            detectionType = DetectionType.valueOf(detectionTypeName.toUpperCase());
        } catch(IllegalArgumentException e) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        EventEngineImpl eventEngine = ((EventEngineImpl) nzyme.getEventEngine());

        // Pull action.
        Optional<EventActionEntry> action = eventEngine.findEventAction(req.actionId());

        if (action.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        // Only actions of the same organization can be subscribed to detection events. System actions cannot.
        if (action.get().organizationId() == null || !action.get().organizationId().equals(req.organizationId())) {
            return Response
                    .status(Response.Status.FORBIDDEN)
                    .entity(ErrorResponse.create("Only event actions of the same organization can be subscribed to detection events."))
                    .build();
        }

        // Check if this event already has this action ID subscribed to it.
        for (SubscriptionEntry sub : eventEngine
                .findAllActionsOfSubscription(req.organizationId(), EventType.DETECTION, detectionType.name())) {
            if (sub.actionId().equals(action.get().uuid())) {
                return Response
                        .status(Response.Status.UNAUTHORIZED)
                        .entity(ErrorResponse.create("Action is already subscribed to this event."))
                        .build();
            }
        }

        eventEngine.subscribeActionToEvent(
                req.organizationId(), EventType.DETECTION, detectionType.name(), action.get().uuid());

        return Response.ok().build();
    }

    @DELETE
    @RESTSecured(value = PermissionLevel.ORGADMINISTRATOR)
    @Path("/detections/types/show/{detectionTypeName}/subscriptions/show/{subscriptionId}")
    @Operation(operationId = "deleteAlertTypeSubscription", summary = "Delete a subscription of a detection type",
            description = "Removes the subscription of an event action to this detection type. Requires "
                    + "organization administrator permissions.",
            externalDocs = @ExternalDocumentation(description = "Subscriptions and actions in the Nzyme documentation",
                    url = "https://go.nzyme.org/detection-alerts-subscriptions"))
    @ApiResponse(responseCode = "200", description = "Subscription deleted.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The subscribed action does not belong to an organization the calling user can administer.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Subscription or the event action behind it not found.", content = @Content)
    public Response unsubscribeActionFromDetectionEvent(@Parameter(hidden = true) @Context SecurityContext sc,
                                                        @Parameter(description = "Subscription UUID.") @PathParam("subscriptionId") @NotNull UUID subscriptionId) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        EventEngineImpl eventEngine = ((EventEngineImpl) nzyme.getEventEngine());

        // Fetch action UUID from subscription.
        Optional<UUID> actionUuid = eventEngine.findActionOfSubscription(subscriptionId);

        if (actionUuid.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        // Fetch action.
        Optional<EventActionEntry> action = eventEngine.findEventAction(actionUuid.get());

        if (action.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        // Check if superadmin or event is subscription of org.
        if (!authenticatedUser.isSuperAdministrator()) {
            if (action.get().organizationId() == null
                    || !(action.get().organizationId().equals(authenticatedUser.getOrganizationId()))) {
                return Response.status(Response.Status.FORBIDDEN).build();
            }
       }

        // Delete subscription.
        eventEngine.unsubscribeActionFromEvent(subscriptionId);

        return Response.ok().build();
    }


    private static SubscriptionDetailsResponse buildSubscriptionDetailsResponse(SubscriptionEntry subscriptionEntry,
                                                                                EventActionEntry eventActionEntry) {
        EventActionType eventActionType = EventActionType.valueOf(eventActionEntry.actionType());

        return SubscriptionDetailsResponse.create(
                subscriptionEntry.uuid(),
                eventActionEntry.uuid(),
                eventActionType.name(),
                eventActionType.getHumanReadable(),
                eventActionEntry.name()
        );
    }

}
