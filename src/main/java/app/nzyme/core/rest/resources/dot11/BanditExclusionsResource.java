package app.nzyme.core.rest.resources.dot11;

import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.TooMuchDataException;
import app.nzyme.core.dot11.bandits.BanditDefinition;
import app.nzyme.core.dot11.bandits.BanditDetections;
import app.nzyme.core.dot11.bandits.BanditExclusions;
import app.nzyme.core.dot11.bandits.BanditSource;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.requests.BanditExclusionRequest;
import app.nzyme.core.rest.responses.dot11.bandits.BanditDetectionsDeletedResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditExclusionImpactResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditExclusionMatchedDetectionResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditExclusionResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditExclusionsListResponse;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.util.filters.Filter;
import app.nzyme.core.util.filters.FilterGroup;
import app.nzyme.core.util.filters.FilterNode;
import app.nzyme.core.util.filters.Filters;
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
import jakarta.ws.rs.DELETE;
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

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Path("/api/dot11/bandits/exclusions")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Bandit Exclusions", description = "Exclusions keep the bandit detection from recording what is known "
        + "and expected, like a legitimate BSSID that happens to share a fingerprint with a bandit. An exclusion "
        + "names a bandit, a BSSID, an SSID, a fingerprint, a device ID or several of them, and leaves out what "
        + "meets all of "
        + "them. An exclusion that names only a bandit switches that bandit off for the tenant. An exclusion "
        + "without a bandit applies to every bandit. A fingerprint is compared at every resolution. A device ID is what a "
        + "bandit names itself with, like the identity of a Pwnagotchi. An exclusion "
        + "applies to all taps of the tenant within 30 seconds and does not change detections that are already "
        + "recorded. Reports are held against the 5,000 newest enabled exclusions of a tenant.",
        externalDocs = @ExternalDocumentation(description = "WiFi bandits in the Nzyme documentation",
                url = "https://go.nzyme.org/wifi-bandits"))
public class BanditExclusionsResource extends Dot11BssidScopedResource {

    private static final String MANAGE_PERMISSION = "dot11_monitoring_manage";

    private static final int MAX_PAGE_SIZE = 250;
    private static final int MAX_IMPACT_DETECTIONS = 25;

    @GET
    @Operation(operationId = "findBanditExclusions", summary = "List bandit exclusions of a tenant",
            description = "Returns the exclusions of the tenant, sorted by name by default. The number of matches "
                    + "and the time of the last one are counted over all taps of the tenant and are null for a "
                    + "user who cannot access all of them. Matches that are less than 15 minutes apart count "
                    + "once. Who created an exclusion is null for a user without the dot11_monitoring_manage "
                    + "feature permission. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Exclusions found.",
            content = @Content(schema = @Schema(implementation = BanditExclusionsListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown sorting column or direction, page size above 250, or sorting or filtering by matches as a user who cannot access all taps of the tenant.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response findAll(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder. Fields: name, description, enabled, bandit_name, bssid, ssid, fingerprint, device_id, match_count.") @QueryParam("filters") String filtersParameter,
                            @Parameter(description = "Sorting column: NAME, ENABLED, BANDIT_NAME, BSSID, SSID, LAST_MATCHED_AT, MATCH_COUNT, CREATED_AT or UPDATED_AT. Defaults to NAME.") @QueryParam("order_column") @Nullable String orderColumnParam,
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

        BanditExclusions.OrderColumn orderColumn = BanditExclusions.OrderColumn.NAME;
        OrderDirection orderDirection = OrderDirection.ASC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = BanditExclusions.OrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        BanditExclusions exclusions = nzyme.getDot11().bandits().exclusions();
        List<UUID> taps = accessibleTaps(sc, organizationId, tenantId);

        // Sorting or filtering by matches would tell a user who is not shown them what they are.
        boolean byMatches = orderColumn == BanditExclusions.OrderColumn.MATCH_COUNT
                || orderColumn == BanditExclusions.OrderColumn.LAST_MATCHED_AT
                || usesField(filters.root(), "match_count");
        if (byMatches && !accessesAllTaps(taps, organizationId, tenantId)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        List<BanditExclusionResponse> result = Lists.newArrayList();
        for (BanditExclusions.Exclusion exclusion : exclusions.findAll(
                filters, orderColumn, orderDirection, limit, offset, organizationId, tenantId)) {
            result.add(toResponse(exclusion, getAuthenticatedUser(sc), taps, organizationId, tenantId, false));
        }

        return Response.ok(BanditExclusionsListResponse.create(
                exclusions.count(filters, organizationId, tenantId), result
        )).build();
    }

    @GET
    @Path("/show/{exclusion_uuid}")
    @Operation(operationId = "findBanditExclusion", summary = "Get a bandit exclusion")
    @ApiResponse(responseCode = "200", description = "Exclusion found.",
            content = @Content(schema = @Schema(implementation = BanditExclusionResponse.class)))
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response findOne(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<BanditExclusions.Exclusion> exclusion = nzyme.getDot11().bandits().exclusions()
                .find(exclusionUuid, organizationId, tenantId);
        if (exclusion.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(toResponse(exclusion.get(), getAuthenticatedUser(sc),
                accessibleTaps(sc, organizationId, tenantId), organizationId, tenantId, true)).build();
    }

    @POST
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}")
    @Operation(operationId = "createBanditExclusion", summary = "Create a bandit exclusion",
            description = "Creates an exclusion. Detections that are already recorded stay. A tenant can have one "
                    + "exclusion per combination of bandit, BSSID, SSID, fingerprint and device ID. The bandit has to "
                    + "exist. "
                    + "Requires the dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "201", description = "Exclusion created.",
            content = @Content(schema = @Schema(implementation = BanditExclusionResponse.class)))
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid name, description, bandit, BSSID, SSID, fingerprint or device ID, the same exclusion exists, or there are 5,000 exclusions already. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response create(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                           @RequestBody(description = "The exclusion.", required = true, content = @Content(mediaType = "application/json"))
                           BanditExclusionRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        // A super administrator passes the access check for a tenant that does not exist or is not of the organization.
        if (nzyme.getAuthenticationService().findTenant(tenantId)
                .filter(tenant -> tenant.organizationUuid().equals(organizationId)).isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        BanditExclusions exclusions = nzyme.getDot11().bandits().exclusions();

        String name;
        String description;
        BanditExclusions.Criteria criteria;
        String banditName;
        try {
            name = validateName(req.name());
            description = validateDescription(req.description());
            criteria = criteria(req);
            banditName = banditName(criteria, null, organizationId, tenantId);

            if (exclusions.exists(criteria, organizationId, tenantId, null)) {
                throw new IllegalArgumentException("There is an exclusion for this already.");
            }

            if (exclusions.isFull(organizationId, tenantId)) {
                throw new IllegalArgumentException("There cannot be more than " + BanditExclusions.MAX_EXCLUSIONS
                        + " exclusions.");
            }
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        AuthenticatedUser user = getAuthenticatedUser(sc);

        BanditExclusions.Exclusion created = exclusions.create(
                organizationId,
                tenantId,
                name,
                description,
                req.enabled() == null || req.enabled(),
                criteria,
                banditName,
                user.getUserId(),
                user.getName(),
                user.getEmail()
        );

        nzyme.getDot11().bandits().changed(organizationId, tenantId);

        return Response.status(Response.Status.CREATED)
                .entity(toResponse(created, user, accessibleTaps(sc, organizationId, tenantId), organizationId,
                        tenantId, false))
                .build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}")
    @Operation(operationId = "updateBanditExclusion", summary = "Update a bandit exclusion",
            description = "Replaces name, description, enabled state and what the exclusion leaves out. The "
                    + "number of matches starts at zero again if what it leaves out changes. Requires the "
                    + "dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Exclusion updated.",
            content = @Content(schema = @Schema(implementation = BanditExclusionResponse.class)))
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid name, description, bandit, BSSID, SSID, fingerprint or device ID, or the same exclusion exists. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response update(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                           @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid,
                           @RequestBody(description = "The new exclusion data.", required = true, content = @Content(mediaType = "application/json"))
                           BanditExclusionRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        BanditExclusions exclusions = nzyme.getDot11().bandits().exclusions();

        Optional<BanditExclusions.Exclusion> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        String name;
        String description;
        BanditExclusions.Criteria criteria;
        String banditName;
        try {
            name = validateName(req.name());
            description = validateDescription(req.description());
            criteria = criteria(req);
            banditName = banditName(criteria, existing.get(), organizationId, tenantId);

            if (exclusions.exists(criteria, organizationId, tenantId, existing.get().id())) {
                throw new IllegalArgumentException("There is another exclusion for this already.");
            }
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        exclusions.update(
                existing.get().id(),
                name,
                description,
                req.enabled() == null ? existing.get().enabled() : req.enabled(),
                criteria,
                banditName
        );

        nzyme.getDot11().bandits().changed(organizationId, tenantId);

        return Response.ok(toResponse(exclusions.find(exclusionUuid, organizationId, tenantId).orElseThrow(),
                getAuthenticatedUser(sc), accessibleTaps(sc, organizationId, tenantId), organizationId, tenantId,
                false)).build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}/enabled/{enabled}")
    @Operation(operationId = "setBanditExclusionEnabled", summary = "Enable or disable a bandit exclusion",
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

        BanditExclusions exclusions = nzyme.getDot11().bandits().exclusions();

        Optional<BanditExclusions.Exclusion> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        exclusions.setEnabled(existing.get().id(), Boolean.parseBoolean(enabledParam));
        nzyme.getDot11().bandits().changed(organizationId, tenantId);

        return Response.ok().build();
    }

    @DELETE
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}")
    @Operation(operationId = "deleteBanditExclusion", summary = "Delete a bandit exclusion",
            description = "Deletes an exclusion. What it left out is detected again. Requires the "
                    + "dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Exclusion deleted.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response delete(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                           @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        BanditExclusions exclusions = nzyme.getDot11().bandits().exclusions();

        Optional<BanditExclusions.Exclusion> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        exclusions.delete(existing.get().id());
        nzyme.getDot11().bandits().changed(organizationId, tenantId);

        return Response.ok().build();
    }

    @POST
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}/apply")
    @Operation(operationId = "applyBanditExclusion", summary = "Apply a bandit exclusion to the recorded detections",
            description = "Deletes what the taps of the tenant that the calling user can access recorded of every "
                    + "detection that matches the exclusion. This cannot be undone. A deleted detection is recorded "
                    + "again if it is seen while no enabled exclusion leaves it out. Requires the "
                    + "dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Exclusion applied. The response holds the number of deleted detections.",
            content = @Content(schema = @Schema(implementation = BanditDetectionsDeletedResponse.class)))
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response apply(@Parameter(hidden = true) @Context SecurityContext sc,
                          @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                          @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                          @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<BanditExclusions.Exclusion> existing = nzyme.getDot11().bandits().exclusions()
                .find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        int deleted = nzyme.getDot11().bandits().detections()
                .deleteCovered(existing.get(), accessibleTaps(sc, organizationId, tenantId));

        return Response.ok(BanditDetectionsDeletedResponse.create(deleted)).build();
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

    private static BanditExclusions.Criteria criteria(BanditExclusionRequest req) {
        BanditSource source = null;
        if (req.banditSource() != null && !req.banditSource().isBlank()) {
            source = BanditSource.ofName(req.banditSource())
                    .orElseThrow(() -> new IllegalArgumentException("The source of a bandit is CONNECT or CUSTOM."));
        }

        return new BanditExclusions.Criteria(source, req.banditId(), req.bssid(), req.ssid(), req.fingerprint(),
                req.deviceId())
                .normalized();
    }

    @Nullable
    private String banditName(BanditExclusions.Criteria criteria,
                              @Nullable BanditExclusions.Exclusion existing,
                              UUID organizationId,
                              UUID tenantId) {
        if (criteria.banditId() == null) {
            return null;
        }

        Optional<BanditDefinition> bandit = nzyme.getDot11().bandits()
                .findDefinition(criteria.banditSource(), criteria.banditId(), organizationId, tenantId);
        if (bandit.isPresent()) {
            return bandit.get().name();
        }

        if (existing != null && criteria.banditSource() == existing.banditSource()
                && criteria.banditId().equals(existing.banditId())) {
            return existing.banditName();
        }

        throw new IllegalArgumentException("There is no such bandit.");
    }

    private static String validateName(@Nullable String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("The name cannot be empty.");
        }

        if (trimmed.length() > BanditExclusions.MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("The name cannot be longer than " + BanditExclusions.MAX_NAME_LENGTH
                    + " characters.");
        }

        return trimmed;
    }

    @Nullable
    private static String validateDescription(@Nullable String description) {
        if (description == null || description.trim().isEmpty()) {
            return null;
        }

        if (description.trim().length() > BanditExclusions.MAX_DESCRIPTION_LENGTH) {
            throw new IllegalArgumentException("The description cannot be longer than "
                    + BanditExclusions.MAX_DESCRIPTION_LENGTH + " characters.");
        }

        return description.trim();
    }

    private static Response unprocessable(String message) {
        return Response.status(422).entity(ErrorResponse.create(message)).build();
    }

    private BanditExclusionResponse toResponse(BanditExclusions.Exclusion exclusion,
                                               AuthenticatedUser user,
                                               List<UUID> taps,
                                               UUID organizationId,
                                               UUID tenantId,
                                               boolean withImpact) {
        // Matches are counted over all taps of the tenant, and who created an exclusion is for those who manage them.
        boolean allTaps = accessesAllTaps(taps, organizationId, tenantId);
        boolean manages = userHasPermission(user, MANAGE_PERMISSION);

        String banditName = exclusion.banditName();
        if (exclusion.banditId() != null) {
            banditName = nzyme.getDot11().bandits()
                    .findDefinition(exclusion.banditSource(), exclusion.banditId(), organizationId, tenantId)
                    .map(BanditDefinition::name)
                    .orElse(banditName);
        }

        return BanditExclusionResponse.create(
                exclusion.uuid(),
                exclusion.name(),
                exclusion.description(),
                exclusion.enabled(),
                exclusion.banditSource() == null ? null : exclusion.banditSource().name(),
                exclusion.banditSource() == null ? null : exclusion.banditSource().title(),
                exclusion.banditId(),
                banditName,
                exclusion.bssid() == null ? null : buildMacResponse(exclusion.bssid(), taps, organizationId, tenantId),
                exclusion.ssid(),
                exclusion.fingerprint(),
                exclusion.deviceId(),
                allTaps ? (Long) exclusion.matchCount() : null,
                allTaps ? exclusion.lastMatchedAt() : null,
                manages ? exclusion.createdByName() : null,
                manages ? exclusion.createdByEmail() : null,
                exclusion.createdAt(),
                exclusion.updatedAt(),
                withImpact ? impact(exclusion, taps) : null
        );
    }

    @Nullable
    private BanditExclusionImpactResponse impact(BanditExclusions.Exclusion exclusion, List<UUID> taps) {
        BanditDetections.Covered covered;
        try {
            covered = nzyme.getDot11().bandits().detections()
                    .findCovered(exclusion, taps, MAX_IMPACT_DETECTIONS);
        } catch (TooMuchDataException e) {
            return null;
        }

        List<BanditExclusionMatchedDetectionResponse> detections = Lists.newArrayList();
        for (BanditDetections.Detection detection : covered.detections()) {
            detections.add(BanditExclusionMatchedDetectionResponse.create(
                    detection.uuid(), detection.banditName(), detection.bssid(), detection.deviceName()
            ));
        }

        return BanditExclusionImpactResponse.create(covered.total(), detections);
    }

}
