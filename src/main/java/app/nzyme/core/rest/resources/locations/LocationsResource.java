package app.nzyme.core.rest.resources.locations;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.AssetManager;
import app.nzyme.core.context.db.MacAddressContextEntry;
import app.nzyme.core.detection.alerts.DetectionAlertService;
import app.nzyme.core.detection.alerts.db.DetectionAlertAttributeEntry;
import app.nzyme.core.detection.alerts.db.DetectionAlertEntry;
import app.nzyme.core.dot11.AccessPointSiblings;
import app.nzyme.core.dot11.Dot11;
import app.nzyme.core.dot11.trilateration.LocationSolver;
import app.nzyme.core.environment.dto.EnvironmentData;
import app.nzyme.core.environment.dto.LocationEnvironmentAlertDetails;
import app.nzyme.core.floorplans.FloorPlans;
import app.nzyme.core.quota.QuotaType;
import app.nzyme.core.floorplans.db.ConnectionEntry;
import app.nzyme.core.floorplans.db.FloorShapeEntry;
import app.nzyme.core.floorplans.db.InfrastructureEntry;
import app.nzyme.core.floorplans.db.TapAttachmentEntry;
import app.nzyme.core.floorplans.db.TenantLocationEntry;
import app.nzyme.core.floorplans.db.TenantLocationFloorEntry;
import app.nzyme.core.rest.requests.*;
import app.nzyme.core.rest.responses.floorplans.TenantLocationFloorListResponse;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.security.authentication.db.TenantEntry;
import app.nzyme.core.rest.RestHelpers;
import app.nzyme.core.rest.RestTools;
import app.nzyme.core.rest.TrilaterationLocator;
import app.nzyme.core.rest.UserAuthenticatedResource;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.responses.alerts.DetectionAlertDetailsResponse;
import app.nzyme.core.rest.responses.dot11.Dot11MacAddressContextResponse;
import app.nzyme.core.rest.responses.dot11.Dot11MacAddressResponse;
import app.nzyme.core.rest.responses.ethernet.EthernetMacAddressResponse;
import app.nzyme.core.rest.responses.locations.*;
import app.nzyme.core.rest.responses.taps.TapHighLevelInformationDetailsResponse;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.Tools;
import app.nzyme.plugin.Subsystem;
import app.nzyme.plugin.distributed.messaging.ClusterMessage;
import app.nzyme.plugin.distributed.messaging.MessageType;
import app.nzyme.plugin.rest.security.PermissionLevel;
import app.nzyme.plugin.rest.security.RESTSecured;
import com.google.common.base.Strings;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import io.swagger.v3.oas.annotations.ExternalDocumentation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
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
import org.joda.time.DateTime;

import java.time.ZoneId;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static app.nzyme.core.environment.EnvironmentService.*;

@Path("/api/locations/organizations/{organization_id}/tenants/{tenant_id}")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Locations", description = "A location groups the taps of a tenant that are deployed at the same "
        + "physical site, for example a campus or a building. Its floors have a layout of outlines, rooms, staircases, walls "
        + "and outdoor areas, with all coordinates in meters. Taps are placed on a floor or attached to the "
        + "infrastructure devices and connections of the location. Reading is open to every user of the tenant. "
        + "Creating and changing locations, floors, infrastructure, connections and tap placements requires the "
        + "locations_manage feature permission.",
        externalDocs = @ExternalDocumentation(description = "Locations in the Nzyme documentation",
                url = "https://go.nzyme.org/locations"))
public class LocationsResource extends UserAuthenticatedResource {

    private static final Logger LOG = LogManager.getLogger(LocationsResource.class);

    private static final String MANAGE_PERMISSION = "locations_manage";
    private static final int RECORDED_BSSIDS_HOURS = 24;

    @Inject
    private NzymeNode nzyme;

    @GET
    @Operation(operationId = "findLocations", summary = "List locations of a tenant",
            description = "Returns a summary of every location of the tenant with its floors, its taps and the "
                    + "current environmental data. Environmental data is null for locations without latitude and "
                    + "longitude. Up to 15 active detection alerts that were raised at a location are included, and "
                    + "only if the calling user holds the alerts_view feature permission. Taps and alerts without a "
                    + "location are not part of this list.",
            externalDocs = @ExternalDocumentation(description = "Environmental monitoring in the Nzyme documentation",
                    url = "https://go.nzyme.org/environmental-monitoring"))
    @ApiResponse(responseCode = "200", description = "Locations found.",
            content = @Content(array = @ArraySchema(
                    schema = @Schema(implementation = LocationSummaryResponse.class))))
    @ApiResponse(responseCode = "401", description = "Organization or tenant not accessible by the calling user.", content = @Content)
    public Response findAll(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId) {
        AuthenticatedUser user = getAuthenticatedUser(sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }

        List<LocationSummaryResponse> locations = Lists.newArrayList();
        for (TenantLocationEntry location : nzyme.getAuthenticationService()
                .findAllTenantLocations(organizationId, tenantId, Integer.MAX_VALUE, 0)) {

            locations.add(buildLocationSummary(location, user, organizationId, tenantId));
        }

        return Response.ok(locations).build();
    }

    @GET
    @Path("/show/{location_id}")
    @Operation(operationId = "findLocation", summary = "Get a location of a tenant",
            description = "Returns the floors, the taps, the environmental data and the timezone of the location. "
                    + "The timezone and the environmental data are only set if the location has a latitude and a "
                    + "longitude, and only severe environmental alerts that are currently relevant are included. Up "
                    + "to 15 active detection alerts that were raised at the location are included, and only if the "
                    + "calling user holds the alerts_view feature permission.",
            externalDocs = @ExternalDocumentation(description = "Environmental monitoring in the Nzyme documentation",
                    url = "https://go.nzyme.org/environmental-monitoring"))
    @ApiResponse(responseCode = "200", description = "Location found.",
            content = @Content(schema = @Schema(implementation = LocationSummaryResponse.class)))
    @ApiResponse(responseCode = "401", description = "Organization or tenant not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Location not found.", content = @Content)
    public Response findOne(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Location UUID.") @PathParam("location_id") UUID locationId,
                            @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId) {
        AuthenticatedUser user = getAuthenticatedUser(sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }

        Optional<TenantLocationEntry> location = nzyme.getAuthenticationService()
                .findTenantLocation(locationId, organizationId, tenantId);

        if (location.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(buildLocationSummary(location.get(), user, organizationId, tenantId)).build();
    }

    @GET
    @Path("/none")
    @Operation(operationId = "findNoLocation", summary = "Get taps and alerts without a location",
            description = "Returns the taps of the tenant that are not placed at a location, reduced to the taps "
                    + "the calling user can access, and the number of active detection alerts that were raised "
                    + "without a location. The alert count is null if the calling user does not hold the "
                    + "alerts_view feature permission. The name is the location name that such alerts carry and "
                    + "that the location filter of the alert search matches.")
    @ApiResponse(responseCode = "200", description = "Summary found.",
            content = @Content(schema = @Schema(implementation = NoLocationSummaryResponse.class)))
    @ApiResponse(responseCode = "401", description = "Organization or tenant not accessible by the calling user.", content = @Content)
    public Response findNoLocation(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                   @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId) {
        AuthenticatedUser user = getAuthenticatedUser(sc);

        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.UNAUTHORIZED).build();
        }

        List<UUID> accessibleTaps = nzyme.getTapManager().allTapUUIDsAccessibleByUser(user, organizationId, tenantId);

        Set<UUID> locations = nzyme.getAuthenticationService()
                .findAllTenantLocations(organizationId, tenantId, Integer.MAX_VALUE, 0)
                .stream()
                .map(TenantLocationEntry::uuid)
                .collect(Collectors.toSet());

        List<TapHighLevelInformationDetailsResponse> taps = Lists.newArrayList();
        for (Tap tap : nzyme.getTapManager().findAllTapsOfTenant(organizationId, tenantId)) {
            if (accessibleTaps.contains(tap.uuid())
                    && (tap.locationId() == null || !locations.contains(tap.locationId()))) {
                taps.add(TapHighLevelInformationDetailsResponse.create(
                        tap.uuid(), tap.name(), null, null, Tools.isTapActive(tap.lastReport())
                ));
            }
        }

        return Response.ok(NoLocationSummaryResponse.create(
                DetectionAlertService.NO_LOCATION_NAME,
                taps.size(),
                userHasPermission(user, "alerts_view")
                        ? nzyme.getDetectionAlertService().countActiveAlertsOfLocation(organizationId, tenantId, null)
                        : null,
                taps
        )).build();
    }

    @POST
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Operation(operationId = "createLocation", summary = "Create a location",
            description = "Creates a location and invalidates the environment data cache on all cluster nodes. "
                    + "Requires the locations_manage feature permission.",
            externalDocs = @ExternalDocumentation(description = "Locations in the Nzyme documentation",
                    url = "https://go.nzyme.org/locations"))
    @ApiResponse(responseCode = "201", description = "Location created.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Another location has this name, the name is \"No Location\", which is reserved for alerts and taps without a location, or the locations quota is exceeded.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response createLocation(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                   @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                   @RequestBody(description = "Name, description and coordinates of the new location.", required = true, content = @Content(mediaType = "application/json")) @NotNull @Valid CreateTenantLocationRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId) || !tenantExists(organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<Response> nameRejection = rejectLocationName(organizationId, tenantId, req.name());
        if (nameRejection.isPresent()) {
            return nameRejection.get();
        }

        if (!nzyme.getQuotaService().isTenantQuotaAvailable(organizationId, tenantId, QuotaType.LOCATIONS)) {
            return unprocessable("Location quota exceeded. Please contact your administrator.");
        }

        nzyme.getAuthenticationService().createTenantLocation(
                organizationId, tenantId, req.name(), Strings.emptyToNull(req.description()), req.latitude(), req.longitude()
        );

        invalidateEnvironmentData();

        return Response.status(Response.Status.CREATED).build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/show/{location_id}")
    @Operation(operationId = "updateLocation", summary = "Update a location",
            description = "Invalidates the environment data cache on all cluster nodes. Requires the "
                    + "locations_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Location updated.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Location not found or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Another location has the new name, or the new name is \"No Location\", which is reserved for alerts and taps without a location.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response updateLocation(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                   @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                   @Parameter(description = "Location UUID.") @PathParam("location_id") UUID locationId,
                                   @RequestBody(description = "New name, description and coordinates of the location.", required = true, content = @Content(mediaType = "application/json")) @NotNull @Valid UpdateTenantLocationRequest req) {
        Optional<TenantLocationEntry> location = accessibleLocation(sc, organizationId, tenantId, locationId);
        if (location.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        // A location keeps the name it has, also one it shares with another location from before names were unique.
        if (!location.get().name().trim().equalsIgnoreCase(req.name().trim())) {
            Optional<Response> nameRejection = rejectLocationName(organizationId, tenantId, req.name());
            if (nameRejection.isPresent()) {
                return nameRejection.get();
            }
        }

        nzyme.getAuthenticationService().updateTenantLocation(
                location.get().id(), req.name(), Strings.emptyToNull(req.description()), req.latitude(), req.longitude()
        );

        invalidateEnvironmentData();

        return Response.ok().build();
    }

    @DELETE
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/show/{location_id}")
    @Operation(operationId = "deleteLocation", summary = "Delete a location",
            description = "A location can only be deleted after all of its floors are gone. Requires the "
                    + "locations_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Location deleted.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Location not found or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The location still has floors.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response deleteLocation(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                   @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                   @Parameter(description = "Location UUID.") @PathParam("location_id") UUID locationId) {
        Optional<TenantLocationEntry> location = accessibleLocation(sc, organizationId, tenantId, locationId);
        if (location.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (nzyme.getFloorPlans().countFloors(location.get().uuid()) > 0) {
            return unprocessable("A location can only be deleted after all of its floors are deleted.");
        }

        nzyme.getAuthenticationService().deleteTenantLocation(location.get().id());

        return Response.ok().build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/show/{location_id}/environment/alerts/eventing/enabled/{enabled}")
    @Operation(operationId = "updateLocationEnvironmentalAlertEventing",
            summary = "Toggle environmental alert eventing of a location",
            description = "Controls whether severe environmental alerts of this location raise detection events "
                    + "and trigger the event actions subscribed to them. Environmental monitoring needs Nzyme "
                    + "Connect and a location with latitude and longitude. Requires the locations_manage feature "
                    + "permission.",
            externalDocs = @ExternalDocumentation(description = "Environmental monitoring in the Nzyme documentation",
                    url = "https://go.nzyme.org/environmental-monitoring"))
    @ApiResponse(responseCode = "200", description = "Setting updated.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Location not found or not accessible by the calling user.", content = @Content)
    public Response setEnvironmentalAlertEventing(@Parameter(hidden = true) @Context SecurityContext sc,
                                                  @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                                  @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                                  @Parameter(description = "Location UUID.") @PathParam("location_id") UUID locationId,
                                                  @Parameter(description = "Set to true to enable eventing, false to disable it.") @PathParam("enabled") boolean enabled) {
        Optional<TenantLocationEntry> location = accessibleLocation(sc, organizationId, tenantId, locationId);
        if (location.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        nzyme.getAuthenticationService().setEnvironmentalAlertEventingOfTenantLocation(location.get().id(), enabled);
        nzyme.getAuthenticationService().updateUpdatedAtOfTenantLocation(location.get().id());

        return Response.ok().build();
    }

    @GET
    @Path("/show/{location_id}/building")
    @Operation(operationId = "findLocationBuilding", summary = "Get the building of a location",
            description = "Returns the floors of the location with their layouts, the infrastructure devices, the "
                    + "connections between them and the taps. A floor that is drawn with the layout of another "
                    + "floor names that floor in layout_floor_id and has no shapes of its own. All coordinates are "
                    + "in meters. The taps are all taps of the tenant that the calling user can access, also those "
                    + "that are not placed or that are at another location. Position and attachment are only set "
                    + "for taps at this location. An access point lists the BSSIDs of the networks it serves. The revision changes with every save of the building and is "
                    + "passed back when saving. A location has up to " + FloorPlans.MAXIMUM_FLOORS_PER_LOCATION
                    + " floors, " + FloorPlans.MAXIMUM_INFRASTRUCTURE_PER_LOCATION + " infrastructure devices and "
                    + FloorPlans.MAXIMUM_CONNECTIONS_PER_LOCATION + " connections.")
    @ApiResponse(responseCode = "200", description = "Building found.",
            content = @Content(schema = @Schema(implementation = BuildingResponse.class)))
    @ApiResponse(responseCode = "404", description = "Location not found or not accessible by the calling user.", content = @Content)
    public Response findBuilding(@Parameter(hidden = true) @Context SecurityContext sc,
                                 @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                 @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                 @Parameter(description = "Location UUID.") @PathParam("location_id") UUID locationId) {
        if (accessibleLocation(sc, organizationId, tenantId, locationId).isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(buildingResponse(sc, organizationId, tenantId, locationId)).build();
    }

    private BuildingResponse buildingResponse(SecurityContext sc, UUID organizationId, UUID tenantId, UUID locationId) {
        FloorPlans floorPlans = nzyme.getFloorPlans();

        Map<UUID, List<FloorShapeResponse>> shapes = Maps.newHashMap();
        for (FloorShapeEntry shape : floorPlans.findShapesOfLocation(locationId)) {
            shapes.computeIfAbsent(shape.floorId(), k -> Lists.newArrayList()).add(shapeResponse(shape));
        }

        List<BuildingFloorResponse> floors = Lists.newArrayList();
        for (TenantLocationFloorEntry floor : floorPlans.findFloors(locationId)) {
            floors.add(floorResponse(floor, shapes.getOrDefault(floor.uuid(), List.of())));
        }

        Map<UUID, List<String>> bssids = floorPlans.findInfrastructureBssids(locationId);
        List<InfrastructureEntry> devices = floorPlans.findInfrastructure(locationId);
        Set<String> macs = devices.stream().map(InfrastructureEntry::macAddress).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<String, AssetManager.AssetState> assets = nzyme.getAssetsManager()
                .findAssetStatesByMacs(macs, organizationId, tenantId);
        Map<String, Optional<MacAddressContextEntry>> contexts = nzyme.getContextService()
                .findMacAddressContexts(macs, organizationId, tenantId);
        List<InfrastructureResponse> infrastructure = devices.stream()
                .map(device -> infrastructureResponse(device, bssids.getOrDefault(device.uuid(), List.of()),
                        assets, contexts))
                .collect(Collectors.toList());

        List<ConnectionResponse> connections = floorPlans.findConnections(locationId).stream()
                .map(LocationsResource::connectionResponse)
                .collect(Collectors.toList());

        Map<UUID, TapAttachmentEntry> attachments = Maps.newHashMap();
        for (TapAttachmentEntry attachment : floorPlans.findTapAttachments(locationId)) {
            attachments.put(attachment.tapUuid(), attachment);
        }

        Map<UUID, String> locationNames = Maps.newHashMap();
        for (TenantLocationEntry l : nzyme.getAuthenticationService()
                .findAllTenantLocations(organizationId, tenantId, Integer.MAX_VALUE, 0)) {
            locationNames.put(l.uuid(), l.name());
        }

        Set<UUID> accessibleTaps = Sets.newHashSet(nzyme.getTapManager()
                .allTapUUIDsAccessibleByUser(getAuthenticatedUser(sc), organizationId, tenantId));

        List<BuildingTapResponse> taps = Lists.newArrayList();
        for (Tap tap : nzyme.getTapManager().findAllTapsOfTenant(organizationId, tenantId)) {
            if (!accessibleTaps.contains(tap.uuid())) {
                continue;
            }

            boolean here = locationId.equals(tap.locationId());
            TapAttachmentEntry attachment = attachments.get(tap.uuid());

            taps.add(BuildingTapResponse.create(
                    tap.uuid(),
                    tap.name(),
                    Tools.isTapActive(tap.lastReport()),
                    locationNames.containsKey(tap.locationId()) ? tap.locationId() : null,
                    locationNames.get(tap.locationId()),
                    here ? tap.floorId() : null,
                    here ? tap.x() : null,
                    here ? tap.y() : null,
                    attachment == null ? null : TapAttachmentResponse.create(
                            attachment.attachmentType(), attachment.infrastructureId(), attachment.connectionId())
            ));
        }
        taps.sort(Comparator.comparing(BuildingTapResponse::name, String.CASE_INSENSITIVE_ORDER));

        return BuildingResponse.create(floorPlans.findBuildingRevision(locationId),
                floorPlans.findBuildingNorth(locationId), floors, infrastructure, connections, taps);
    }

    @GET
    @Path("/show/{location_id}/floors")
    @Operation(operationId = "findLocationFloors", summary = "List floors of a location",
            description = "Returns the floors of a location, each with the taps that have a position on it and that "
                    + "the calling user can access. The page size is limited to " + RestHelpers.MAX_PAGE_SIZE + ".")
    @ApiResponse(responseCode = "200", description = "Floors found.",
            content = @Content(schema = @Schema(implementation = TenantLocationFloorListResponse.class)))
    @ApiResponse(responseCode = "404", description = "Location not found or not accessible by the calling user.", content = @Content)
    public Response findFloors(@Parameter(hidden = true) @Context SecurityContext sc,
                               @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                               @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                               @Parameter(description = "Location UUID.") @PathParam("location_id") UUID locationId,
                               @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                               @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        Optional<TenantLocationEntry> location = accessibleLocation(sc, organizationId, tenantId, locationId);
        if (location.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(RestTools.buildFloorList(nzyme, location.get(), getAuthenticatedUser(sc),
                RestHelpers.pageSize(limit), Math.max(offset, 0))).build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/show/{location_id}/building")
    @Operation(operationId = "saveLocationBuilding", summary = "Save the building of a location",
            description = "Replaces the floors, floor layouts, infrastructure devices and connections of the "
                    + "location by the passed ones in a single step. What is not passed is deleted, together with "
                    + "the tap placements on it, also those of taps that the calling user cannot access. A floor, "
                    + "device or connection with a UUID that is not known yet is created with that UUID. The BSSIDs "
                    + "of an access point are replaced by the passed ones, and a BSSID that an access point of "
                    + "another location of the tenant has is refused. The "
                    + "placement of a tap is only changed for taps that are passed, that the calling user can "
                    + "access and whose position or attachment differs from the stored one. A tap with a position "
                    + "or an attachment is moved to this location if it is at another one. Nzyme uses the "
                    + "positions of the taps on a floor to trilaterate the position of WiFi signal sources. The "
                    + "revision must be the one that was returned when the building was read: a building that was "
                    + "changed in the meantime is not overwritten. All coordinates are in meters. Requires the "
                    + "locations_manage feature permission.",
            externalDocs = @ExternalDocumentation(description = "WiFi trilateration in the Nzyme documentation",
                    url = "https://go.nzyme.org/wifi-trilateration"))
    @ApiResponse(responseCode = "200", description = "Building saved. Returns the building with its new revision.",
            content = @Content(schema = @Schema(implementation = BuildingResponse.class)))
    @ApiResponse(responseCode = "404", description = "Location not found or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "409", description = "The building was changed since the passed revision.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "422", description = "Invalid building. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response saveBuilding(@Parameter(hidden = true) @Context SecurityContext sc,
                                 @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                 @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                 @Parameter(description = "Location UUID.") @PathParam("location_id") UUID locationId,
                                 @RequestBody(description = "The building.", required = true, content = @Content(mediaType = "application/json")) @NotNull BuildingRequest req) {
        if (accessibleLocation(sc, organizationId, tenantId, locationId).isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Set<UUID> accessibleTaps = Sets.newHashSet(nzyme.getTapManager()
                .allTapUUIDsAccessibleByUser(getAuthenticatedUser(sc), organizationId, tenantId));

        try {
            if (req.revision() == null) {
                throw new IllegalArgumentException("No revision passed.");
            }

            nzyme.getFloorPlans().saveBuilding(locationId, req.revision(), buildingState(req, accessibleTaps));
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        } catch (FloorPlans.BuildingChangedException e) {
            return Response.status(Response.Status.CONFLICT)
                    .entity(ErrorResponse.create("The building was changed by someone else in the meantime."))
                    .build();
        }

        return Response.ok(buildingResponse(sc, organizationId, tenantId, locationId)).build();
    }

    @GET
    @Path("/show/{location_id}/floors/{floor_id}/path-loss-exponent")
    @Operation(operationId = "estimateFloorPathLossExponent", summary = "Estimate the path loss exponent of a floor",
            description = "Estimates the path loss exponent of a floor from the access points that are placed on it in "
                    + "the saved building and have BSSIDs assigned. Their places are known, so the exponent follows "
                    + "from how much weaker the placed taps of the location recorded them at a greater distance. The "
                    + "recordings of the last hour are used, of up to " + TrilaterationLocator.MAXIMUM_CALIBRATION_BSSIDS
                    + " BSSIDs, from taps that the calling user can access and that were not moved in that hour. "
                    + "The estimate is null if there are fewer than six pairs of access points and taps, if it may "
                    + "be off by more than 1.0, or if reading the recordings fails. The response then tells the "
                    + "reason. The floor is not changed.")
    @ApiResponse(responseCode = "200", description = "Estimate calculated, or no estimate possible.",
            content = @Content(schema = @Schema(implementation = PathLossExponentEstimateResponse.class)))
    @ApiResponse(responseCode = "404", description = "Location or floor not found, or not accessible by the calling user.", content = @Content)
    public Response estimatePathLossExponent(@Parameter(hidden = true) @Context SecurityContext sc,
                                             @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                             @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                             @Parameter(description = "Location UUID.") @PathParam("location_id") UUID locationId,
                                             @Parameter(description = "Floor UUID.") @PathParam("floor_id") UUID floorId) {
        Optional<TenantLocationEntry> location = accessibleLocation(sc, organizationId, tenantId, locationId);
        if (location.isEmpty() || nzyme.getFloorPlans().findFloors(locationId).stream()
                .noneMatch(floor -> floor.uuid().equals(floorId))) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<UUID> taps = nzyme.getSubsystems().isEnabled(Subsystem.DOT11, organizationId, tenantId)
                ? nzyme.getTapManager().allTapUUIDsAccessibleByUser(getAuthenticatedUser(sc), organizationId, tenantId)
                : List.of();

        LocationSolver.ExponentEstimate estimate;
        try {
            estimate = new TrilaterationLocator(nzyme).estimatePathLossExponent(location.get(), floorId, taps);
        } catch (Exception e) {
            LOG.warn("Could not estimate the path loss exponent of a floor.", e);
            return Response.ok(PathLossExponentEstimateResponse.create(null, null, 0, 0, "NOT_AVAILABLE", 0,
                    LocationSolver.MINIMUM_PAIRS_FOR_EXPONENT)).build();
        }

        boolean found = estimate.finding() == LocationSolver.ExponentFinding.FOUND;
        return Response.ok(PathLossExponentEstimateResponse.create(
                found ? Math.round(estimate.exponent() * 10) / 10.0 : null,
                found ? Math.round(estimate.uncertainty() * 10) / 10.0 : null,
                estimate.places(),
                estimate.taps(),
                switch (estimate.finding()) {
                    case FOUND -> null;
                    case NO_SOURCES -> "NO_ACCESS_POINTS";
                    case TOO_FEW_PAIRS -> "TOO_FEW_RECORDINGS";
                    case NOT_CLEAR -> "NOT_CLEAR";
                },
                estimate.pairs(),
                LocationSolver.MINIMUM_PAIRS_FOR_EXPONENT
        )).build();
    }

    @GET
    @Path("/show/{location_id}/building/bssids")
    @Operation(operationId = "findAccessPointBssids", summary = "Look up the BSSIDs of an access point",
            description = "Returns what is known about the passed BSSIDs, which are taken as those of one access "
                    + "point: the SSIDs each of them advertised in the last 24 hours, the monitored networks that "
                    + "expect it and the access point it is assigned to in the saved buildings of the tenant. Also "
                    + "returns other recorded BSSIDs whose address differs from one of the passed ones only in the "
                    + "first octet and the lower half of the last octet. Devices derive the addresses of their "
                    + "virtual access points this way, so these are likely further BSSIDs of the same access point. "
                    + "The address is chosen by the sender, so this is a hint and no proof. Only recordings of taps "
                    + "the calling user can access are used, and none if reading them fails or takes too long. Up to " + FloorPlans.MAXIMUM_BSSIDS_PER_ACCESS_POINT
                    + " BSSIDs can be passed. Monitored networks are only included if the calling user holds the "
                    + "dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "BSSIDs looked up.",
            content = @Content(schema = @Schema(implementation = AccessPointBssidsResponse.class)))
    @ApiResponse(responseCode = "404", description = "Location not found or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid BSSIDs. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response findAccessPointBssids(@Parameter(hidden = true) @Context SecurityContext sc,
                                          @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                          @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                          @Parameter(description = "Location UUID.") @PathParam("location_id") UUID locationId,
                                          @Parameter(description = "Comma separated list of BSSIDs.") @QueryParam("bssids") String bssidsParameter) {
        if (accessibleLocation(sc, organizationId, tenantId, locationId).isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<String> bssids;
        try {
            bssids = FloorPlans.validBssids(FloorPlans.InfrastructureType.ACCESS_POINT,
                    Strings.isNullOrEmpty(bssidsParameter) ? List.of() : Arrays.asList(bssidsParameter.split(",")));
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        AuthenticatedUser user = getAuthenticatedUser(sc);
        List<UUID> taps = nzyme.getSubsystems().isEnabled(Subsystem.DOT11, organizationId, tenantId)
                ? nzyme.getTapManager().allTapUUIDsAccessibleByUser(user, organizationId, tenantId) : List.of();

        AccessPointSiblings.Device device;
        try {
            DateTime now = DateTime.now();
            device = nzyme.getDot11().accessPointSiblings()
                    .findOfDevice(bssids, TimeRange.create(now.minusHours(RECORDED_BSSIDS_HOURS), now, false), taps);
        } catch (Exception e) {
            LOG.warn("Could not look up the recordings of the BSSIDs of an access point.", e);
            device = new AccessPointSiblings.Device(List.of(), List.of(), false);
        }

        Map<String, AccessPointSiblings.Sibling> recorded = Maps.newHashMap();
        device.recorded().forEach(sibling -> recorded.put(sibling.bssid(), sibling));

        List<String> all = Lists.newArrayList(bssids);
        device.siblings().forEach(sibling -> all.add(sibling.bssid()));

        Map<String, FloorPlans.AccessPointOfBssid> accessPoints = nzyme.getFloorPlans()
                .findAccessPointsOfBssids(organizationId, tenantId, all);

        Map<String, List<BssidMonitoredNetworkResponse>> monitoredNetworks = null;
        if (userHasPermission(user, "dot11_monitoring_manage")) {
            monitoredNetworks = Maps.newHashMap();
            for (Dot11.MonitoredNetworkOfBSSID network : nzyme.getDot11()
                    .findMonitoredNetworksOfBSSIDs(organizationId, tenantId, all)) {
                monitoredNetworks.computeIfAbsent(network.bssid(), k -> Lists.newArrayList())
                        .add(BssidMonitoredNetworkResponse.create(network.networkUuid(), network.ssid()));
            }
        }

        Map<String, Optional<MacAddressContextEntry>> contexts = nzyme.getContextService()
                .findMacAddressContexts(all, organizationId, tenantId);

        List<AccessPointBssidResponse> own = Lists.newArrayList();
        for (String bssid : bssids) {
            own.add(accessPointBssidResponse(bssid, recorded.get(bssid), monitoredNetworks, accessPoints, contexts));
        }

        List<AccessPointBssidResponse> similar = Lists.newArrayList();
        for (AccessPointSiblings.Sibling sibling : device.siblings()) {
            similar.add(accessPointBssidResponse(sibling.bssid(), sibling, monitoredNetworks, accessPoints, contexts));
        }

        return Response.ok(AccessPointBssidsResponse.create(own, similar, device.limited())).build();
    }

    private AccessPointBssidResponse accessPointBssidResponse(String bssid,
                                                              @Nullable AccessPointSiblings.Sibling recorded,
                                                              @Nullable Map<String, List<BssidMonitoredNetworkResponse>> monitoredNetworks,
                                                              Map<String, FloorPlans.AccessPointOfBssid> accessPoints,
                                                              Map<String, Optional<MacAddressContextEntry>> contexts) {
        return AccessPointBssidResponse.create(
                Dot11MacAddressResponse.create(
                        bssid,
                        nzyme.getOuiService().lookup(bssid).orElse(null),
                        null,
                        contexts.getOrDefault(bssid, Optional.empty())
                                .map(context -> Dot11MacAddressContextResponse.create(
                                        context.name(), context.description(), context.notes()
                                ))
                                .orElse(null)
                ),
                recorded == null ? List.of() : recorded.ssids(),
                recorded == null ? null : recorded.lastSeen(),
                monitoredNetworks == null ? null : monitoredNetworks.getOrDefault(bssid, List.of()),
                accessPoints.containsKey(bssid) ? BssidAccessPointResponse.create(accessPoints.get(bssid)) : null
        );
    }

    private static FloorPlans.BuildingState buildingState(BuildingRequest req, Set<UUID> accessibleTaps) {
        if (req.floors() == null || req.infrastructure() == null || req.connections() == null) {
            throw new IllegalArgumentException("Floors, infrastructure and connections must be passed.");
        }

        List<FloorPlans.FloorState> floors = Lists.newArrayList();
        for (BuildingFloorRequest floor : req.floors()) {
            if (floor == null) {
                throw new IllegalArgumentException("Empty floor passed.");
            }

            floors.add(new FloorPlans.FloorState(
                    floor.id(),
                    FloorPlans.validFloorNumber(floor.number()),
                    FloorPlans.validName(floor.name(), false),
                    FloorPlans.validCeilingHeight(floor.ceilingHeight() == null
                            ? FloorPlans.DEFAULT_CEILING_HEIGHT : floor.ceilingHeight()),
                    FloorPlans.validPathLossExponent(floor.pathLossExponent() == null
                            ? FloorPlans.DEFAULT_PATH_LOSS_EXPONENT : floor.pathLossExponent()),
                    floor.layoutFloorId(),
                    floor.shapes() == null ? List.of() : floor.shapes().stream()
                            .map(shape -> shape == null ? null : new FloorPlans.Shape(shape.kind(),
                                    shape.outdoorType(), shape.name(), true, shape.pathLossExponent(), shape.points(),
                                    shape.roomUse(), shape.color(), shape.landmarkType()))
                            .collect(Collectors.toList())
            ));
        }

        List<FloorPlans.InfrastructureState> infrastructure = Lists.newArrayList();
        for (BuildingInfrastructureRequest device : req.infrastructure()) {
            if (device == null) {
                throw new IllegalArgumentException("Empty infrastructure device passed.");
            }

            FloorPlans.InfrastructureType type = FloorPlans.parse(FloorPlans.InfrastructureType.class,
                    device.type(), "device type");
            infrastructure.add(new FloorPlans.InfrastructureState(
                    device.id(),
                    device.floorId(),
                    type.name(),
                    FloorPlans.validTypeLabel(type, device.typeLabel()),
                    FloorPlans.validName(device.name(), true),
                    FloorPlans.validMacAddress(device.macAddress()),
                    FloorPlans.validCoordinate(device.x()),
                    FloorPlans.validCoordinate(device.y()),
                    FloorPlans.validBssids(type, device.bssids())
            ));
        }

        List<FloorPlans.ConnectionState> connections = Lists.newArrayList();
        for (BuildingConnectionRequest connection : req.connections()) {
            if (connection == null) {
                throw new IllegalArgumentException("Empty connection passed.");
            }

            connections.add(new FloorPlans.ConnectionState(connection.id(), connection.infrastructureAId(),
                    connection.infrastructureBId(), FloorPlans.validSpeed(connection.speedMbps())));
        }

        List<FloorPlans.TapState> taps = Lists.newArrayList();
        for (BuildingTapRequest tap : req.taps() == null ? List.<BuildingTapRequest>of() : req.taps()) {
            if (tap == null || tap.uuid() == null || !accessibleTaps.contains(tap.uuid())) {
                continue;
            }

            // A tap that is only attached is read with the floor of its device. That is not a position.
            TapAttachmentRequest attachment = tap.attachment();
            taps.add(new FloorPlans.TapState(
                    tap.uuid(),
                    tap.x() == null && tap.y() == null ? null : tap.floorId(),
                    tap.x() == null ? null : FloorPlans.validCoordinate(tap.x()),
                    tap.y() == null ? null : FloorPlans.validCoordinate(tap.y()),
                    attachment == null ? null
                            : FloorPlans.parse(FloorPlans.AttachmentType.class, attachment.type(), "attachment type"),
                    attachment == null ? null : attachment.infrastructureId(),
                    attachment == null ? null : attachment.connectionId()
            ));
        }

        return new FloorPlans.BuildingState(req.north(), floors, infrastructure, connections, taps);
    }

    private Optional<TenantLocationEntry> accessibleLocation(SecurityContext sc, UUID organizationId, UUID tenantId, UUID locationId) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Optional.empty();
        }

        return nzyme.getAuthenticationService().findTenantLocation(locationId, organizationId, tenantId);
    }

    private boolean tenantExists(UUID organizationId, UUID tenantId) {
        Optional<TenantEntry> tenant = nzyme.getAuthenticationService().findTenant(tenantId);
        return tenant.isPresent() && tenant.get().organizationUuid().equals(organizationId);
    }

    private Optional<Response> rejectLocationName(UUID organizationId, UUID tenantId, String name) {
        if (name.trim().equalsIgnoreCase(DetectionAlertService.NO_LOCATION_NAME)) {
            return Optional.of(unprocessable("The name \"" + DetectionAlertService.NO_LOCATION_NAME + "\" is reserved."));
        }

        if (nzyme.getAuthenticationService().tenantLocationNameExists(organizationId, tenantId, name)) {
            return Optional.of(unprocessable("A location with this name already exists."));
        }

        return Optional.empty();
    }

    private void invalidateEnvironmentData() {
        nzyme.getMessageBus().sendToAllOnlineNodes(ClusterMessage.create(
                MessageType.INVALIDATE_CACHE,
                Map.of("cache_type", "environment_data"),
                true
        ));
    }

    private static Response unprocessable(String message) {
        return Response.status(422).entity(ErrorResponse.create(message)).build();
    }

    private static BuildingFloorResponse floorResponse(TenantLocationFloorEntry floor, List<FloorShapeResponse> shapes) {
        return BuildingFloorResponse.create(floor.uuid(), floor.number(), floor.name(), floor.ceilingHeight(),
                floor.pathLossExponent(), floor.layoutFloorId(), shapes, floor.createdAt(), floor.updatedAt());
    }

    public static FloorShapeResponse shapeResponse(FloorShapeEntry shape) {
        return FloorShapeResponse.create(shape.uuid(), shape.kind(), shape.outdoorType(), shape.name(),
                shape.closed(), shape.pathLossExponent(), shape.points(), shape.roomUse(), shape.color(),
                shape.landmarkType());
    }

    private InfrastructureResponse infrastructureResponse(InfrastructureEntry device, List<String> bssids,
                                                          Map<String, AssetManager.AssetState> assets,
                                                          Map<String, Optional<MacAddressContextEntry>> contexts) {
        EthernetMacAddressResponse mac = null;
        if (device.macAddress() != null) {
            AssetManager.AssetState asset = assets.get(device.macAddress());
            mac = EthernetMacAddressResponse.create(
                    device.macAddress(),
                    nzyme.getOuiService().lookup(device.macAddress()).orElse(null),
                    asset == null ? null : asset.uuid(),
                    asset == null ? null : asset.isActive(),
                    RestHelpers.macContextEntryToResponse(
                            contexts.getOrDefault(device.macAddress(), Optional.empty()))
            );
        }

        return InfrastructureResponse.create(device.uuid(), device.floorId(), device.deviceType(),
                device.typeLabel(), device.name(), mac, device.x(), device.y(), bssids);
    }

    private static ConnectionResponse connectionResponse(ConnectionEntry connection) {
        return ConnectionResponse.create(connection.uuid(), connection.infrastructureAId(),
                connection.infrastructureBId(), connection.speedMbps());
    }

    private LocationSummaryResponse buildLocationSummary(TenantLocationEntry location,
                                                         AuthenticatedUser user,
                                                         UUID organizationId,
                                                         UUID tenantId) {
        Set<UUID> accessibleTaps = Sets.newHashSet(nzyme.getTapManager()
                .allTapUUIDsAccessibleByUser(user, organizationId, tenantId));
        List<Tap> taps = nzyme.getTapManager().findAllTapsAtLocation(location.uuid()).stream()
                .filter(tap -> accessibleTaps.contains(tap.uuid()))
                .collect(Collectors.toList());

        int detectionAlertCount = (int) nzyme.getDetectionAlertService()
                .countActiveAlertsOfLocation(organizationId, tenantId, location.uuid());

        List<TapHighLevelInformationDetailsResponse> tapsList = Lists.newArrayList();
        for (Tap tap : taps) {
            tapsList.add(TapHighLevelInformationDetailsResponse.create(
                    tap.uuid(), tap.name(), null, null, Tools.isTapActive(tap.lastReport())
            ));
        }

        // Environment data.
        Optional<EnvironmentData> ed = nzyme.getEnvironmentService().getEnvironmentData(location.uuid());
        LocationEnvironmentDataResponse environmentDataResponse;
        if (ed.isPresent()) {
            EnvironmentData x = ed.get();
            List<LocationEnvironmentAlertDetailsResponse> eAlerts = Lists.newArrayList();
            for (LocationEnvironmentAlertDetails a : x.alerts()) {
                if (a.severity() != null && severityOrdinal(a.severity()) < MIN_ALERT_SEVERITY) {
                    continue;
                }

                if (!alertIsCurrentlyRelevant(a)) {
                    continue;
                }

                eAlerts.add(LocationEnvironmentAlertDetailsResponse.create(
                        a.event(),
                        a.severity(),
                        a.certainty(),
                        a.urgency(),
                        a.headline(),
                        a.description(),
                        a.senderName(),
                        a.effective(),
                        a.expires(),
                        a.ends()
                ));
            }

            LocationEnvironmentConditionDetailsResponse condition;
            if (x.condition() != null) {
                condition = LocationEnvironmentConditionDetailsResponse.create(
                        x.condition().displayName(), x.condition().severity()
                );
            } else {
                condition = null;
            }

            environmentDataResponse = LocationEnvironmentDataResponse.create(
                    x.stationId(),
                    x.metar(),
                    condition,
                    x.temperature(),
                    x.windDirection(),
                    x.windSpeed(),
                    x.windGust(),
                    x.visibility(),
                    eAlerts
            );
        } else {
            environmentDataResponse = null;
        }

        // Timezone.
        String timezone;
        if (location.longitude() != null && location.latitude() != null
                && location.longitude() != 0 && location.latitude() != 0) {
            Optional<ZoneId> tz = nzyme.getEnvironmentService()
                    .getTimezoneAtCoordinates(location.longitude(), location.latitude());

            timezone = tz.map(ZoneId::getId).orElse(null);
        } else {
            timezone = null;
        }

        // Detection alerts.
        List<DetectionAlertDetailsResponse> detectionAlerts = Lists.newArrayList();
        if (userHasPermission(user, "alerts_view")) {
            for (DetectionAlertEntry alert : nzyme.getDetectionAlertService()
                    .findActiveAlertsOfLocation(organizationId, tenantId, location.uuid(), 15)) {
                List<DetectionAlertAttributeEntry> attributes = nzyme.getDetectionAlertService()
                        .findAlertAttributes(alert.id());

                detectionAlerts.add(RestTools.buildAlertDetailsResponse(nzyme, alert, attributes, location.name(),
                        Math.max(0, nzyme.getDetectionAlertService().countAlertTimelineEntries(alert.id()) - 1)));
            }
        }

        Set<UUID> floorsWithLayout = nzyme.getFloorPlans().findFloorsWithLayout(location.uuid());

        List<LocationFloorDetailsResponse> floors = Lists.newArrayList();
        for (TenantLocationFloorEntry floor : nzyme.getFloorPlans().findFloors(location.uuid())) {
            int tapCount = (int) taps.stream()
                    .filter(tap -> floor.uuid().equals(tap.floorId()) && tap.x() != null && tap.y() != null)
                    .count();

            floors.add(LocationFloorDetailsResponse.create(
                    floor.uuid(), floor.number(), Tools.buildFloorName(floor),
                    floorsWithLayout.contains(floor.layoutSourceId()), tapCount
            ));
        }


        return LocationSummaryResponse.create(
                location.uuid(),
                location.name(),
                location.description(),
                taps.size(),
                detectionAlertCount,
                detectionAlerts,
                timezone,
                environmentDataResponse,
                location.longitude(),
                location.latitude(),
                tapsList,
                floors,
                location.environmentalAlertEventingEnabled(),
                location.createdAt(),
                location.updatedAt()
        );
    }

}
