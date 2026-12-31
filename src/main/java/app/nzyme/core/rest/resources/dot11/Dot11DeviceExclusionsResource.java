package app.nzyme.core.rest.resources.dot11;

import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.dot11.bandits.BanditDefinition;
import app.nzyme.core.dot11.bandits.DeviceRecognitionExclusions;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.requests.Dot11DeviceExclusionRequest;
import app.nzyme.core.rest.responses.dot11.devices.Dot11DeviceExclusionImpactResponse;
import app.nzyme.core.rest.responses.dot11.devices.Dot11DeviceExclusionReferenceResponse;
import app.nzyme.core.rest.responses.dot11.devices.Dot11DeviceExclusionResponse;
import app.nzyme.core.rest.responses.dot11.devices.Dot11DeviceExclusionsListResponse;
import app.nzyme.core.rest.responses.dot11.devices.Dot11DeviceRecognitionsDeletedResponse;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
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
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Path("/api/dot11/devices/exclusions")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "WiFi Device Recognition Exclusions", description = "An exclusion keeps BSSIDs from being recognized "
        + "by the WiFi device definitions, for example when a definition matches a device it does not describe. "
        + "An exclusion names a device definition, a BSSID or both. With both, the BSSID is not recognized as "
        + "that device. With a BSSID only, the BSSID is not recognized as any device. With a device definition "
        + "only, no BSSID is recognized as that device. What is excluded is not recorded as a recognition and, "
        + "if the device definition is a bandit, not detected as that bandit either. Custom bandits are not "
        + "affected. An exclusion applies to all taps of the tenant, within 30 seconds, and does not change "
        + "recognitions that are already recorded. A tenant can have up to 5,000 exclusions.",
        externalDocs = @ExternalDocumentation(description = "WiFi device definition exclusions in the Nzyme documentation",
                url = "https://go.nzyme.org/wifi-device-definitions-exclusions"))
public class Dot11DeviceExclusionsResource extends Dot11ExclusionsResource {

    private static final String MANAGE_PERMISSION = "dot11_monitoring_manage";

    private static final int MAX_PAGE_SIZE = 250;

    @GET
    @Operation(operationId = "findDot11DeviceExclusions", summary = "List WiFi device recognition exclusions of a tenant",
            description = "Returns the exclusions of the tenant, sorted by name by default. Each exclusion has the "
                    + "number of recorded recognitions that match it at the taps the calling user can access. The "
                    + "number of matches and the time of the last one are counted over all taps of the tenant and "
                    + "are null for a user who cannot access all of them. Who created an exclusion is null for a "
                    + "user without the dot11_monitoring_manage feature permission. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Exclusions found.",
            content = @Content(schema = @Schema(implementation = Dot11DeviceExclusionsListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown sorting column or direction, page size above 250, or sorting or filtering by matches as a user who cannot access all taps of the tenant.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response findAll(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder. Fields: name, description, enabled, device, bssid, match_count.") @QueryParam("filters") String filtersParameter,
                            @Parameter(description = "Sorting column: NAME, ENABLED, DEFINITION, BSSID, LAST_MATCHED_AT, MATCH_COUNT, CREATED_AT or UPDATED_AT. Defaults to NAME.") @QueryParam("order_column") @Nullable String orderColumnParam,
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

        DeviceRecognitionExclusions.OrderColumn orderColumn = DeviceRecognitionExclusions.OrderColumn.NAME;
        OrderDirection orderDirection = OrderDirection.ASC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = DeviceRecognitionExclusions.OrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        DeviceRecognitionExclusions exclusions = nzyme.getDot11().bandits().recognitionExclusions();
        List<UUID> taps = accessibleTaps(sc, organizationId, tenantId);

        // Sorting or filtering by matches would tell a user who is not shown them what they are.
        boolean byMatches = orderColumn == DeviceRecognitionExclusions.OrderColumn.MATCH_COUNT
                || orderColumn == DeviceRecognitionExclusions.OrderColumn.LAST_MATCHED_AT
                || filters.uses("match_count");
        AuthenticatedUser user = getAuthenticatedUser(sc);
        boolean allTaps = accessesAllTaps(user, organizationId, tenantId);
        if (byMatches && !allTaps) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        long total = exclusions.count(filters, organizationId, tenantId);
        List<Dot11DeviceExclusionResponse> result = Lists.newArrayList();
        for (DeviceRecognitionExclusions.Exclusion exclusion : exclusions.findAll(
                filters, orderColumn, orderDirection, limit, offset, organizationId, tenantId)) {
            result.add(toResponse(exclusion, user, taps, allTaps, organizationId, tenantId));
        }

        return Response.ok(Dot11DeviceExclusionsListResponse.create(total, result)).build();
    }

    @GET
    @Path("/show/{exclusion_uuid}")
    @Operation(operationId = "findDot11DeviceExclusion", summary = "Get a WiFi device recognition exclusion",
            description = "Returns one exclusion with the number of recorded recognitions that match it at the "
                    + "taps the calling user can access.")
    @ApiResponse(responseCode = "200", description = "Exclusion found.",
            content = @Content(schema = @Schema(implementation = Dot11DeviceExclusionResponse.class)))
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response findOne(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<DeviceRecognitionExclusions.Exclusion> exclusion = nzyme.getDot11().bandits().recognitionExclusions()
                .find(exclusionUuid, organizationId, tenantId);
        if (exclusion.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(toResponse(exclusion.get(), sc, organizationId, tenantId)).build();
    }

    @POST
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/preview")
    @Operation(operationId = "previewDot11DeviceExclusion", summary = "Preview what a WiFi device recognition exclusion matches",
            description = "Validates the device definition and BSSID and returns the number of recorded "
                    + "recognitions that match them at the taps the calling user can access, without saving "
                    + "anything. If the tenant has an exclusion for the same device definition and BSSID already, "
                    + "it is part of the response. Requires the dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Impact calculated.",
            content = @Content(schema = @Schema(implementation = Dot11DeviceExclusionImpactResponse.class)))
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid device definition ID or BSSID, or neither of them. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response preview(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                            @Parameter(description = "UUID of an exclusion that is not reported as existing, for the exclusion that is being edited.") @QueryParam("except") @Nullable UUID except,
                            @RequestBody(description = "The device definition and BSSID. Name and description are ignored.", required = true, content = @Content(mediaType = "application/json"))
                            Dot11DeviceExclusionRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        DeviceRecognitionExclusions exclusions = nzyme.getDot11().bandits().recognitionExclusions();

        DeviceRecognitionExclusions.Criteria criteria;
        try {
            criteria = criteria(req).normalized();
            definitionName(criteria, except == null ? null
                    : exclusions.find(except, organizationId, tenantId).orElse(null));
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        Optional<DeviceRecognitionExclusions.Exclusion> existing = exclusions
                .findByCriteria(criteria, organizationId, tenantId, except);

        return Response.ok(Dot11DeviceExclusionImpactResponse.create(
                exclusions.countMatchingRecognitions(criteria, accessibleTaps(sc, organizationId, tenantId)),
                existing.map(e -> Dot11DeviceExclusionReferenceResponse.create(e.uuid(), e.name(), e.enabled()))
                        .orElse(null)
        )).build();
    }

    @POST
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}")
    @Operation(operationId = "createDot11DeviceExclusion", summary = "Create a WiFi device recognition exclusion",
            description = "Creates an exclusion. It takes effect within 30 seconds. Recognitions that are already "
                    + "recorded stay. A tenant can have one exclusion per combination of device definition and "
                    + "BSSID and up to 5,000 exclusions. Requires the dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "201", description = "Exclusion created.",
            content = @Content(schema = @Schema(implementation = Dot11DeviceExclusionResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid name, device definition or BSSID, an exclusion for the same device definition and BSSID exists, or the tenant has 5,000 exclusions. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response create(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                           @RequestBody(description = "The exclusion.", required = true, content = @Content(mediaType = "application/json"))
                           Dot11DeviceExclusionRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        DeviceRecognitionExclusions exclusions = nzyme.getDot11().bandits().recognitionExclusions();

        String name;
        String description;
        DeviceRecognitionExclusions.Criteria criteria;
        String definitionName;
        try {
            name = validateName(req.name(), DeviceRecognitionExclusions.MAX_NAME_LENGTH);
            description = validateDescription(req.description(), DeviceRecognitionExclusions.MAX_DESCRIPTION_LENGTH);
            criteria = criteria(req).normalized();
            definitionName = definitionName(criteria, null);
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        // A super administrator passes the access check for a tenant that does not exist or is not of the organization.
        if (nzyme.getAuthenticationService().findTenant(tenantId)
                .filter(tenant -> tenant.organizationUuid().equals(organizationId)).isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        AuthenticatedUser user = getAuthenticatedUser(sc);

        DeviceRecognitionExclusions.Exclusion created;
        try {
            created = exclusions.create(
                    organizationId,
                    tenantId,
                    name,
                    description,
                    req.enabled() == null || req.enabled(),
                    criteria,
                    definitionName,
                    user.getUserId(),
                    user.getName(),
                    user.getEmail()
            );
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        nzyme.getDot11().bandits().changed(organizationId, tenantId);

        return Response.status(Response.Status.CREATED)
                .entity(toResponse(created, sc, organizationId, tenantId))
                .build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}")
    @Operation(operationId = "updateDot11DeviceExclusion", summary = "Update a WiFi device recognition exclusion",
            description = "Replaces name, description, enabled state, device definition and BSSID of an exclusion. "
                    + "The number of matches starts at zero again if the device definition or the BSSID changes. "
                    + "Requires the dot11_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "200", description = "Exclusion updated.",
            content = @Content(schema = @Schema(implementation = Dot11DeviceExclusionResponse.class)))
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid name, device definition or BSSID, or another exclusion for the same device definition and BSSID exists. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response update(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                           @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid,
                           @RequestBody(description = "The new exclusion data.", required = true, content = @Content(mediaType = "application/json"))
                           Dot11DeviceExclusionRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        DeviceRecognitionExclusions exclusions = nzyme.getDot11().bandits().recognitionExclusions();

        Optional<DeviceRecognitionExclusions.Exclusion> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        String name;
        String description;
        DeviceRecognitionExclusions.Criteria criteria;
        String definitionName;
        try {
            name = validateName(req.name(), DeviceRecognitionExclusions.MAX_NAME_LENGTH);
            description = validateDescription(req.description(), DeviceRecognitionExclusions.MAX_DESCRIPTION_LENGTH);
            criteria = criteria(req).normalized();
            definitionName = definitionName(criteria, existing.get());
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        try {
            exclusions.update(
                    existing.get(),
                    organizationId,
                    tenantId,
                    name,
                    description,
                    req.enabled() == null ? existing.get().enabled() : req.enabled(),
                    criteria,
                    definitionName
            );
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        nzyme.getDot11().bandits().changed(organizationId, tenantId);

        Optional<DeviceRecognitionExclusions.Exclusion> updated = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (updated.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(toResponse(updated.get(), sc, organizationId, tenantId)).build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}/enabled/{enabled}")
    @Operation(operationId = "setDot11DeviceExclusionEnabled", summary = "Enable or disable a WiFi device recognition exclusion",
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

        DeviceRecognitionExclusions exclusions = nzyme.getDot11().bandits().recognitionExclusions();

        Optional<DeviceRecognitionExclusions.Exclusion> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        exclusions.setEnabled(existing.get().id(), enabled);
        nzyme.getDot11().bandits().changed(organizationId, tenantId);

        return Response.ok().build();
    }

    @POST
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}/apply")
    @Operation(operationId = "applyDot11DeviceExclusion", summary = "Apply a WiFi device recognition exclusion to the recorded recognitions",
            description = "Deletes the recognitions that the taps of the tenant that the calling user can access "
                    + "recorded and that match the exclusion. This cannot be undone. A deleted recognition is "
                    + "recorded again if the BSSID matches the device definition while the exclusion is not "
                    + "enabled. Detected bandits are not deleted. Requires the dot11_monitoring_manage feature "
                    + "permission.")
    @ApiResponse(responseCode = "200", description = "Exclusion applied. The response holds the number of deleted recognitions.",
            content = @Content(schema = @Schema(implementation = Dot11DeviceRecognitionsDeletedResponse.class)))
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

        DeviceRecognitionExclusions exclusions = nzyme.getDot11().bandits().recognitionExclusions();

        Optional<DeviceRecognitionExclusions.Exclusion> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        int deleted;
        try {
            deleted = exclusions.deleteMatchingRecognitions(existing.get().criteria(),
                    accessibleTaps(sc, organizationId, tenantId));
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        return Response.ok(Dot11DeviceRecognitionsDeletedResponse.create(deleted)).build();
    }

    @DELETE
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}")
    @Operation(operationId = "deleteDot11DeviceExclusion", summary = "Delete a WiFi device recognition exclusion",
            description = "Deletes an exclusion. What it excluded is recognized again. Requires the "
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

        DeviceRecognitionExclusions exclusions = nzyme.getDot11().bandits().recognitionExclusions();

        Optional<DeviceRecognitionExclusions.Exclusion> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        exclusions.delete(existing.get().id());
        nzyme.getDot11().bandits().changed(organizationId, tenantId);

        return Response.ok().build();
    }

    private static DeviceRecognitionExclusions.Criteria criteria(Dot11DeviceExclusionRequest req) {
        return new DeviceRecognitionExclusions.Criteria(req.definitionId(), req.bssid());
    }

    private Optional<BanditDefinition> definition(@Nullable String id) {
        return id == null ? Optional.empty()
                : nzyme.getDot11().bandits().catalog().flatMap(catalog -> catalog.definition(id));
    }

    // An exclusion can outlive its device definition.
    @Nullable
    private String definitionName(DeviceRecognitionExclusions.Criteria criteria,
                                  @Nullable DeviceRecognitionExclusions.Exclusion existing) {
        if (criteria.definitionId() == null) {
            return null;
        }

        Optional<BanditDefinition> definition = definition(criteria.definitionId());
        if (definition.isPresent()) {
            return definition.get().name();
        }

        if (existing != null && criteria.definitionId().equals(existing.definitionId())) {
            return existing.definitionName();
        }

        throw new IllegalArgumentException("The device definition does not exist.");
    }

    private Dot11DeviceExclusionResponse toResponse(DeviceRecognitionExclusions.Exclusion exclusion,
                                                    SecurityContext sc,
                                                    UUID organizationId,
                                                    UUID tenantId) {
        AuthenticatedUser user = getAuthenticatedUser(sc);

        return toResponse(exclusion, user, accessibleTaps(sc, organizationId, tenantId),
                accessesAllTaps(user, organizationId, tenantId), organizationId, tenantId);
    }

    private Dot11DeviceExclusionResponse toResponse(DeviceRecognitionExclusions.Exclusion exclusion,
                                                    AuthenticatedUser user,
                                                    List<UUID> taps,
                                                    boolean allTaps,
                                                    UUID organizationId,
                                                    UUID tenantId) {
        long matching = 0;
        try {
            matching = nzyme.getDot11().bandits().recognitionExclusions()
                    .countMatchingRecognitions(exclusion.criteria(), taps);
        } catch (IllegalArgumentException e) {
            // Invalid criteria in the database. The exclusion is shown, but without its recognitions.
        }

        boolean manages = userHasPermission(user, MANAGE_PERMISSION);

        Optional<BanditDefinition> definition = definition(exclusion.definitionId());

        return Dot11DeviceExclusionResponse.create(
                exclusion.uuid(),
                exclusion.name(),
                exclusion.description(),
                exclusion.enabled(),
                exclusion.definitionId(),
                definition.map(BanditDefinition::name).orElse(exclusion.definitionName()),
                definition.isPresent(),
                exclusion.bssid() == null ? null : buildMacResponse(exclusion.bssid(), taps, organizationId, tenantId),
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
