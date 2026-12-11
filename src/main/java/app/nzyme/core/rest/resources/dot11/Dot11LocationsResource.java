package app.nzyme.core.rest.resources.dot11;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.shared.db.TapBasedSignalStrengthResult;
import app.nzyme.core.dot11.db.TapBasedSignalStrengthResultHistogramEntry;
import app.nzyme.core.dot11.trilateration.LocationSolver;
import app.nzyme.core.floorplans.db.TenantLocationEntry;
import app.nzyme.core.rest.RestHelpers;
import app.nzyme.core.rest.RestTools;
import app.nzyme.core.rest.TrilaterationLocator;
import app.nzyme.core.rest.TapDataHandlingResource;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.constraints.MacAddress;
import app.nzyme.core.rest.responses.floorplans.*;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.plugin.rest.security.PermissionLevel;
import app.nzyme.plugin.rest.security.RESTSecured;
import com.google.common.collect.Lists;
import io.swagger.v3.oas.annotations.ExternalDocumentation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Nullable;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;

import java.util.*;

@Path("/api/dot11/locations")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Trilateration", description = "Physical location of WiFi signal sources. Nzyme locates a BSSID or a "
        + "client in the building of a location from the signal strength that the taps placed on its floors "
        + "recorded. The tap selector is not used here: Nzyme always considers all placed taps of the location "
        + "that the calling user can access.",
        externalDocs = @ExternalDocumentation(description = "WiFi trilateration in the Nzyme documentation",
                url = "https://go.nzyme.org/wifi-trilateration"))
public class Dot11LocationsResource extends TapDataHandlingResource {

    @Inject
    private NzymeNode nzyme;

    @GET
    @Path("/show/{locationId}/floors")
    @Operation(operationId = "findDot11LocationFloors", summary = "List floors of a location",
            description = "Returns the floors of a location of the calling user's own tenant, each with the taps "
                    + "placed on it, their positions and the path loss exponent of the floor. Floors without a name "
                    + "are named after their number.")
    @ApiResponse(responseCode = "200", description = "Floors found.",
            content = @Content(schema = @Schema(implementation = TenantLocationFloorListResponse.class)))
    @ApiResponse(responseCode = "404", description = "Location not found or not accessible by the calling user.", content = @Content)
    public Response findAllFloorsOfLocation(@Parameter(hidden = true) @Context SecurityContext sc,
                                            @Parameter(description = "Location UUID.") @PathParam("locationId") UUID locationId,
                                            @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                                            @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        // Find location.
        Optional<TenantLocationEntry> location = nzyme.getAuthenticationService()
                .findTenantLocation(locationId, authenticatedUser.getOrganizationId(), authenticatedUser.getTenantId());

        if (location.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(RestTools.buildFloorList(nzyme, location.get(), authenticatedUser,
                RestHelpers.pageSize(limit), Math.max(offset, 0))).build();
    }

    @GET
    @Path("/locate/bssid/{bssid}")
    @Operation(operationId = "findDot11BssidLocation", summary = "Locate a BSSID in a building",
            description = TrilaterationLocator.DESCRIPTION + " If the BSSID is assigned to an access point of a building, the "
                    + "response names it and tells how far the position is from where it is drawn.")
    @ApiResponse(responseCode = "200", description = "Location calculated.",
            content = @Content(schema = @Schema(implementation = TrilaterationResponse.class)))
    @ApiResponse(responseCode = "400", description = "No placed tap that the calling user can access recorded the "
            + "BSSID in the time range, or a floor was passed without its location.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "Location or floor not found, or not accessible by the calling user.", content = @Content)
    public Response bssidLocation(@Parameter(hidden = true) @Context SecurityContext sc,
                                  @Parameter(description = "BSSID MAC address.") @MacAddress @PathParam("bssid") @NotEmpty String bssidParam,
                                  @Parameter(description = "Floor UUID, to only consider positions on this floor. Needs the location.") @QueryParam("floor_uuid") @Nullable UUID floorUuid,
                                  @Parameter(description = "Location UUID. Omit to let Nzyme pick the location of the tap that recorded the strongest signal.") @QueryParam("location_uuid") @Nullable UUID locationUuid,
                                  @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        String bssid = bssidParam.toUpperCase();
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        List<UUID> accessibleTaps = allAccessibleTapIds(authenticatedUser, nzyme);

        return new TrilaterationLocator(nzyme).locate(
                authenticatedUser,
                locationUuid,
                floorUuid,
                nzyme.getDot11().findBSSIDSignalStrengthPerTap(bssid, timeRange, accessibleTaps),
                taps -> nzyme.getDot11()
                        .getBSSIDSignalStrengthPerTapHistogram(bssid, timeRange, Bucketing.getConfig(timeRange), taps),
                timeRange,
                LocationSolver.Source.ACCESS_POINT,
                "BSSID " + bssid,
                bssid
        );
    }

    @GET
    @Path("/locate/client/{mac}")
    @Operation(operationId = "findDot11ClientLocation", summary = "Locate a WiFi client in a building",
            description = TrilaterationLocator.DESCRIPTION + " Signal strength from the connected and the disconnected view of "
                    + "the client is merged.")
    @ApiResponse(responseCode = "200", description = "Location calculated.",
            content = @Content(schema = @Schema(implementation = TrilaterationResponse.class)))
    @ApiResponse(responseCode = "400", description = "No placed tap that the calling user can access recorded the "
            + "client in the time range, or a floor was passed without its location.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "404", description = "Location or floor not found, or not accessible by the calling user.", content = @Content)
    public Response clientLocation(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Client MAC address.") @MacAddress @PathParam("mac") @NotEmpty String macParam,
                                   @Parameter(description = "Floor UUID, to only consider positions on this floor. Needs the location.") @QueryParam("floor_uuid") @Nullable UUID floorUuid,
                                   @Parameter(description = "Location UUID. Omit to let Nzyme pick the location of the tap that recorded the strongest signal.") @QueryParam("location_uuid") @Nullable UUID locationUuid,
                                   @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        String mac = macParam.toUpperCase();
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        List<UUID> accessibleTaps = allAccessibleTapIds(authenticatedUser, nzyme);

        List<TapBasedSignalStrengthResult> strengths = Lists.newArrayList();
        strengths.addAll(nzyme.getDot11().findBssidClientSignalStrengthPerTap(mac, timeRange, accessibleTaps));
        strengths.addAll(nzyme.getDot11().findDisconnectedClientSignalStrengthPerTap(mac, timeRange, accessibleTaps));

        return new TrilaterationLocator(nzyme).locate(
                authenticatedUser,
                locationUuid,
                floorUuid,
                strengths,
                taps -> {
                    Bucketing.BucketingConfiguration bucketing = Bucketing.getConfig(timeRange);
                    List<TapBasedSignalStrengthResultHistogramEntry> signals = Lists.newArrayList();
                    signals.addAll(nzyme.getDot11()
                            .getConnectedClientSignalStrengthPerTapHistogram(mac, timeRange, bucketing, taps));
                    signals.addAll(nzyme.getDot11()
                            .getDisconnectedClientSignalStrengthPerTapHistogram(mac, timeRange, bucketing, taps));

                    return signals;
                },
                timeRange,
                LocationSolver.Source.CLIENT,
                "Client " + mac,
                null
        );
    }

}
