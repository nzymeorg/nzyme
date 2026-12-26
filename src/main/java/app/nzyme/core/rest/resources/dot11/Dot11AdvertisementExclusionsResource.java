package app.nzyme.core.rest.resources.dot11;

import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.dot11.advertisements.AdvertisementExclusions;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.requests.AdvertisementExclusionRequest;
import app.nzyme.core.rest.responses.dot11.advertisements.AdvertisementAnomaliesDeletedResponse;
import app.nzyme.core.rest.responses.dot11.advertisements.AdvertisementExclusionImpactResponse;
import app.nzyme.core.rest.responses.dot11.advertisements.AdvertisementExclusionReferenceResponse;
import app.nzyme.core.rest.responses.dot11.advertisements.AdvertisementExclusionResponse;
import app.nzyme.core.rest.responses.dot11.advertisements.AdvertisementExclusionsListResponse;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.util.filters.Filter;
import app.nzyme.core.util.filters.FilterGroup;
import app.nzyme.core.util.filters.FilterNode;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.plugin.rest.security.PermissionLevel;
import app.nzyme.plugin.rest.security.RESTSecured;
import com.google.common.collect.Lists;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Nullable;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Path("/api/dot11/advertisements/exclusions")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Advertisement Exclusions", description = "Exclusions keep the advertisement anomaly detections from "
        + "recording what is known and expected. An exclusion names one BSSID or one fingerprint. A "
        + "BSSID is left out by the Multiple SSIDs detection, for a device that advertises several SSIDs from one "
        + "address by design. A fingerprint is left out by the Beacon Swarm detection, which then does not count "
        + "BSSIDs with that fingerprint, for devices of one make that keep appearing together. Frames that "
        + "someone else sends from an excluded BSSID or with an excluded fingerprint are left out as well. An "
        + "exclusion applies to all taps of the tenant and does not change anomalies that are already recorded.")
public class Dot11AdvertisementExclusionsResource extends Dot11BssidScopedResource {

    private static final String MANAGE_PERMISSION = "dot11_monitoring_manage";

    private static final int MAXIMUM_NAME_LENGTH = 128;
    private static final int MAXIMUM_DESCRIPTION_LENGTH = 10000;
    private static final int MAX_PAGE_SIZE = 250;

    @GET
    @Operation(operationId = "findAdvertisementExclusions", summary = "List advertisement exclusions of a tenant",
            description = "Returns the exclusions of the tenant, sorted by name by default. Each exclusion has the "
                    + "number of recorded anomalies about its BSSID or fingerprint at the taps the calling user "
                    + "can access. The number of matches and the time of the last one are counted over all taps "
                    + "of the tenant and are null for a user who cannot access all of them. Who created an "
                    + "exclusion is null for a user without the dot11_monitoring_manage feature permission. "
                    + "Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Exclusions found.",
            content = @Content(schema = @Schema(implementation = AdvertisementExclusionsListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown sorting column or direction, page size above 250, or sorting or filtering by matches as a user who cannot access all taps of the tenant.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response findAll(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder. Fields: name, description, enabled, bssid, fingerprint, match_count.") @QueryParam("filters") String filtersParameter,
                            @Parameter(description = "Sorting column: NAME, ENABLED, LAST_MATCHED_AT, MATCH_COUNT, CREATED_AT or UPDATED_AT. Defaults to NAME.") @QueryParam("order_column") @Nullable String orderColumnParam,
                            @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                            @Parameter(description = "Page size. Cannot exceed 250.") @QueryParam("limit") int limit,
                            @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (limit > MAX_PAGE_SIZE || limit < 0 || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Filters filters = parseFilters(filtersParameter, sc);

        AdvertisementExclusions.OrderColumn orderColumn = AdvertisementExclusions.OrderColumn.NAME;
        OrderDirection orderDirection = OrderDirection.ASC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = AdvertisementExclusions.OrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        AdvertisementExclusions exclusions = nzyme.getDot11().advertisementExclusions();
        List<UUID> taps = accessibleTaps(sc, organizationId, tenantId);

        // Sorting or filtering by matches would tell a user who is not shown them what they are.
        boolean byMatches = orderColumn == AdvertisementExclusions.OrderColumn.MATCH_COUNT
                || orderColumn == AdvertisementExclusions.OrderColumn.LAST_MATCHED_AT
                || usesField(filters.root(), "match_count");
        if (byMatches && !accessesAllTaps(taps, organizationId, tenantId)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        long total = exclusions.count(filters, organizationId, tenantId);
        List<AdvertisementExclusionResponse> result = Lists.newArrayList();
        for (AdvertisementExclusions.Exclusion exclusion : exclusions.findAll(
                filters, orderColumn, orderDirection, limit, offset, organizationId, tenantId)) {
            result.add(toResponse(exclusion, getAuthenticatedUser(sc), taps, organizationId, tenantId));
        }

        return Response.ok(AdvertisementExclusionsListResponse.create(total, result)).build();
    }

    @GET
    @Path("/show/{exclusion_uuid}")
    @Operation(operationId = "findAdvertisementExclusion", summary = "Get an advertisement exclusion",
            description = "Returns one exclusion with the number of recorded anomalies about its BSSID or "
                    + "fingerprint at the taps the calling user can access.")
    @ApiResponse(responseCode = "200", description = "Exclusion found.",
            content = @Content(schema = @Schema(implementation = AdvertisementExclusionResponse.class)))
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response findOne(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<AdvertisementExclusions.Exclusion> exclusion = nzyme.getDot11().advertisementExclusions()
                .find(exclusionUuid, organizationId, tenantId);
        if (exclusion.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(toResponse(exclusion.get(), getAuthenticatedUser(sc), accessibleTaps(sc, organizationId, tenantId),
                organizationId, tenantId)).build();
    }

    @POST
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/preview")
    @Operation(operationId = "previewAdvertisementExclusion", summary = "Preview what an exclusion would leave out",
            description = "Validates the BSSID or fingerprint and returns which detection it applies to and the "
                    + "number of recorded anomalies about it at the taps the calling user can access, without "
                    + "saving anything. If the tenant has an exclusion for the value already, it is part of the "
                    + "response. Requires the dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Impact calculated.",
            content = @Content(schema = @Schema(implementation = AdvertisementExclusionImpactResponse.class)))
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid BSSID or fingerprint. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response preview(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                            @Parameter(description = "UUID of an exclusion that is not reported as existing, for the exclusion that is being edited.") @QueryParam("except") @Nullable UUID except,
                            @RequestBody(description = "The BSSID or fingerprint. Name and description are ignored.", required = true, content = @Content(mediaType = "application/json"))
                            AdvertisementExclusionRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        AdvertisementExclusions.Criteria criteria;
        try {
            criteria = criteria(req).normalized();
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        AdvertisementExclusions exclusions = nzyme.getDot11().advertisementExclusions();
        AdvertisementExclusions.Exclusion existing = exclusions.findByValues(
                criteria.bssid() == null ? List.of() : List.of(criteria.bssid()),
                criteria.fingerprint() == null ? List.of() : List.of(criteria.fingerprint()),
                organizationId, tenantId
        ).values().stream().filter(e -> !e.uuid().equals(except)).findFirst().orElse(null);

        return Response.ok(AdvertisementExclusionImpactResponse.create(
                criteria.appliesTo().name(),
                exclusions.countMatchingAnomalies(criteria, accessibleTaps(sc, organizationId, tenantId)),
                existing == null ? null
                        : AdvertisementExclusionReferenceResponse.create(existing.uuid(), existing.name(), existing.enabled())
        )).build();
    }

    @POST
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}")
    @Operation(operationId = "createAdvertisementExclusion", summary = "Create an advertisement exclusion",
            description = "Creates an exclusion. It takes effect with the next run of the detection, within a "
                    + "minute. Anomalies that are already recorded stay. A tenant can have one exclusion per BSSID "
                    + "and one per fingerprint. Requires the dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "201", description = "Exclusion created.",
            content = @Content(schema = @Schema(implementation = AdvertisementExclusionResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid name, BSSID or fingerprint, or an exclusion for the BSSID or fingerprint exists. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response create(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                           @RequestBody(description = "The exclusion.", required = true, content = @Content(mediaType = "application/json"))
                           AdvertisementExclusionRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        AdvertisementExclusions exclusions = nzyme.getDot11().advertisementExclusions();

        String name;
        String description;
        AdvertisementExclusions.Criteria criteria;
        try {
            name = validateName(req.name());
            description = validateDescription(req.description());
            criteria = criteria(req).normalized();
            refuseDuplicate(exclusions, criteria, organizationId, tenantId, null);
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        // A super administrator passes the access check for a tenant that does not exist or is not of the organization.
        if (nzyme.getAuthenticationService().findTenant(tenantId)
                .filter(tenant -> tenant.organizationUuid().equals(organizationId)).isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        AuthenticatedUser user = getAuthenticatedUser(sc);

        AdvertisementExclusions.Exclusion created = exclusions.create(
                organizationId,
                tenantId,
                name,
                description,
                req.enabled() == null || req.enabled(),
                criteria,
                user.getUserId(),
                user.getName(),
                user.getEmail()
        );

        return Response.status(Response.Status.CREATED)
                .entity(toResponse(created, user, accessibleTaps(sc, organizationId, tenantId), organizationId, tenantId))
                .build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}")
    @Operation(operationId = "updateAdvertisementExclusion", summary = "Update an advertisement exclusion",
            description = "Replaces name, description, enabled state and the BSSID or fingerprint of an exclusion. "
                    + "The number of matches starts at zero again if the BSSID or fingerprint changes. "
                    + "Requires the dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "200", description = "Exclusion updated.",
            content = @Content(schema = @Schema(implementation = AdvertisementExclusionResponse.class)))
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid name, BSSID or fingerprint, or another exclusion for the BSSID or fingerprint exists. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response update(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                           @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid,
                           @RequestBody(description = "The new exclusion data.", required = true, content = @Content(mediaType = "application/json"))
                           AdvertisementExclusionRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        AdvertisementExclusions exclusions = nzyme.getDot11().advertisementExclusions();

        Optional<AdvertisementExclusions.Exclusion> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        String name;
        String description;
        AdvertisementExclusions.Criteria criteria;
        try {
            name = validateName(req.name());
            description = validateDescription(req.description());
            criteria = criteria(req).normalized();
            refuseDuplicate(exclusions, criteria, organizationId, tenantId, existing.get().id());
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        exclusions.update(
                existing.get().id(),
                name,
                description,
                req.enabled() == null ? existing.get().enabled() : req.enabled(),
                criteria
        );

        return Response.ok(toResponse(exclusions.find(exclusionUuid, organizationId, tenantId).orElseThrow(),
                getAuthenticatedUser(sc),
                accessibleTaps(sc, organizationId, tenantId), organizationId, tenantId)).build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}/enabled/{enabled}")
    @Operation(operationId = "setAdvertisementExclusionEnabled", summary = "Enable or disable an advertisement exclusion",
            description = "A disabled exclusion is kept but no longer applied. Requires the "
                    + "dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Exclusion updated.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The enabled state is neither true nor false.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response setEnabled(@Parameter(hidden = true) @Context SecurityContext sc,
                               @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                               @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                               @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid,
                               @Parameter(description = "true or false.") @PathParam("enabled") String enabledParam) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!"true".equals(enabledParam) && !"false".equals(enabledParam)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }
        boolean enabled = Boolean.parseBoolean(enabledParam);

        AdvertisementExclusions exclusions = nzyme.getDot11().advertisementExclusions();

        Optional<AdvertisementExclusions.Exclusion> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        exclusions.setEnabled(existing.get().id(), enabled);

        return Response.ok().build();
    }

    @POST
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}/apply")
    @Operation(operationId = "applyAdvertisementExclusion", summary = "Apply an advertisement exclusion to the recorded anomalies",
            description = "Deletes the anomalies that the taps of the tenant that the calling user can access "
                    + "recorded and that match the exclusion. This cannot be undone. A deleted anomaly is recorded "
                    + "again if it is seen while the exclusion is not enabled. Requires the "
                    + "dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Exclusion applied. The response holds the number of deleted anomalies.",
            content = @Content(schema = @Schema(implementation = AdvertisementAnomaliesDeletedResponse.class)))
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The exclusion has invalid criteria.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response apply(@Parameter(hidden = true) @Context SecurityContext sc,
                          @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                          @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                          @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        AdvertisementExclusions exclusions = nzyme.getDot11().advertisementExclusions();

        Optional<AdvertisementExclusions.Exclusion> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        int deleted;
        try {
            deleted = exclusions.deleteMatchingAnomalies(existing.get().criteria(),
                    accessibleTaps(sc, organizationId, tenantId));
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        return Response.ok(AdvertisementAnomaliesDeletedResponse.create(deleted)).build();
    }

    @DELETE
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}")
    @Operation(operationId = "deleteAdvertisementExclusion", summary = "Delete an advertisement exclusion",
            description = "Deletes an exclusion. The detection records anomalies about its BSSID or fingerprint "
                    + "again. Requires the dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Exclusion deleted.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response delete(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                           @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        AdvertisementExclusions exclusions = nzyme.getDot11().advertisementExclusions();

        Optional<AdvertisementExclusions.Exclusion> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        exclusions.delete(existing.get().id());

        return Response.ok().build();
    }

    private List<UUID> accessibleTaps(SecurityContext sc, UUID organizationId, UUID tenantId) {
        return nzyme.getTapManager().allTapUUIDsAccessibleByUser(getAuthenticatedUser(sc), organizationId, tenantId);
    }

    private boolean accessesAllTaps(List<UUID> taps, UUID organizationId, UUID tenantId) {
        return nzyme.getTapManager().findAllTapsOfTenant(organizationId, tenantId).stream()
                .allMatch(tap -> taps.contains(tap.uuid()));
    }

    private static boolean usesField(FilterNode node, String field) {
        if (node instanceof Filter filter) {
            return field.equals(filter.field());
        }

        return node instanceof FilterGroup group && group.items().stream().anyMatch(item -> usesField(item, field));
    }

    private static AdvertisementExclusions.Criteria criteria(AdvertisementExclusionRequest req) {
        return new AdvertisementExclusions.Criteria(req.bssid(), req.fingerprint());
    }

    private static void refuseDuplicate(AdvertisementExclusions exclusions,
                                        AdvertisementExclusions.Criteria criteria,
                                        UUID organizationId,
                                        UUID tenantId,
                                        @Nullable Long exceptId) {
        if (exclusions.exists(criteria, organizationId, tenantId, exceptId)) {
            throw new IllegalArgumentException(criteria.bssid() != null
                    ? "There is an exclusion for this BSSID already."
                    : "There is an exclusion for this fingerprint already.");
        }
    }

    private static String validateName(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("The name cannot be empty.");
        }

        if (trimmed.length() > MAXIMUM_NAME_LENGTH) {
            throw new IllegalArgumentException("The name cannot be longer than " + MAXIMUM_NAME_LENGTH + " characters.");
        }

        return trimmed;
    }

    private static String validateDescription(String description) {
        if (description == null || description.trim().isEmpty()) {
            return null;
        }

        if (description.length() > MAXIMUM_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("The description is too long.");
        }

        return description.trim();
    }

    private static Response unprocessable(String message) {
        return Response.status(422).entity(ErrorResponse.create(message)).build();
    }

    private AdvertisementExclusionResponse toResponse(AdvertisementExclusions.Exclusion exclusion,
                                                      AuthenticatedUser user,
                                                      List<UUID> taps,
                                                      UUID organizationId,
                                                      UUID tenantId) {
        long matching = 0;
        String appliesTo = exclusion.bssid() != null ? "MULTIPLE_SSIDS" : "BEACON_SWARM";
        try {
            matching = nzyme.getDot11().advertisementExclusions().countMatchingAnomalies(exclusion.criteria(), taps);
        } catch (IllegalArgumentException e) {
            // Invalid criteria in the database. The exclusion is shown, but without its anomalies.
        }

        // Matches are counted over all taps of the tenant, and who created an exclusion is for those who manage them.
        boolean allTaps = accessesAllTaps(taps, organizationId, tenantId);
        boolean manages = userHasPermission(user, MANAGE_PERMISSION);

        return AdvertisementExclusionResponse.create(
                exclusion.uuid(),
                exclusion.name(),
                exclusion.description(),
                exclusion.enabled(),
                appliesTo,
                exclusion.bssid() == null ? null : buildMacResponse(exclusion.bssid(), taps, organizationId, tenantId),
                exclusion.fingerprint(),
                allTaps ? (Long) exclusion.matchCount() : null,
                allTaps ? exclusion.lastMatchedAt() : null,
                matching,
                manages ? exclusion.createdByName() : null,
                manages ? exclusion.createdByEmail() : null,
                exclusion.createdAt(),
                exclusion.updatedAt()
        );
    }

}
