package app.nzyme.core.rest.resources.ethernet;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.db.AssetEntry;
import app.nzyme.core.assets.recognition.RecognitionExclusionEffect;
import app.nzyme.core.assets.recognition.RecognitionExclusionMatcher;
import app.nzyme.core.assets.recognition.RecognitionExclusions;
import app.nzyme.core.assets.recognition.db.RecognitionExclusionEntry;
import app.nzyme.core.assets.recognition.definitions.DeviceCategory;
import app.nzyme.core.assets.recognition.definitions.DeviceDefinition;
import app.nzyme.core.assets.recognition.definitions.DeviceDefinitions;
import app.nzyme.core.context.db.MacAddressContextEntry;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.ethernet.segmentation.Segment;
import app.nzyme.core.rest.TapDataHandlingResource;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.requests.DeviceRecognitionExclusionRequest;
import app.nzyme.core.rest.responses.ethernet.EthernetMacAddressResponse;
import app.nzyme.core.rest.responses.ethernet.assets.recognition.DeviceRecognitionExclusionImpactResponse;
import app.nzyme.core.rest.responses.ethernet.assets.recognition.DeviceRecognitionExclusionMatchedAssetResponse;
import app.nzyme.core.rest.responses.ethernet.assets.recognition.DeviceRecognitionExclusionResponse;
import app.nzyme.core.rest.responses.ethernet.assets.recognition.DeviceRecognitionExclusionsListResponse;
import app.nzyme.core.rest.responses.ethernet.assets.recognition.DeviceReferenceResponse;
import app.nzyme.core.rest.responses.ethernet.assets.recognition.DeviceSegmentReferenceResponse;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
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
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static app.nzyme.core.rest.RestHelpers.macContextEntryToResponse;

@Path("/api/ethernet/assets/recognition/exclusions")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Device Recognition Exclusions", description = "Exclusions keep assets from being recognized as a "
        + "device, or from raising an alert when they are recognized as a known-bad device. An exclusion matches "
        + "assets by MAC address or vendor prefix, by network, by segment, or by a combination of them, and is "
        + "optionally limited to certain device definitions or categories. Use them for devices that are known "
        + "and approved, such as the KVM devices of a lab network, or for assets that are recognized wrongly.")
public class DeviceRecognitionExclusionsResource extends TapDataHandlingResource {

    private static final String MANAGE_PERMISSION = "ethernet_assets_manage";

    private static final int MAXIMUM_NAME_LENGTH = 128;
    private static final int MAXIMUM_DESCRIPTION_LENGTH = 10000;
    private static final int MAXIMUM_PAGE_SIZE = 250;

    @Inject
    private NzymeNode nzyme;

    @GET
    @Operation(operationId = "findDeviceRecognitionExclusions", summary = "List device recognition exclusions of a tenant",
            description = "Returns the exclusions of the tenant, sorted by name by default. Each exclusion includes "
                    + "which known assets it currently covers. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Exclusions found.",
            content = @Content(schema = @Schema(implementation = DeviceRecognitionExclusionsListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown sorting column or direction, page size above 250 or negative offset.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response findAll(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder. Fields: name, description, enabled, effect, mac, address_cidr, match_count.") @QueryParam("filters") String filtersParameter,
                            @Parameter(description = "Sorting column: NAME, ENABLED, EFFECT, MAC, ADDRESS_CIDR, LAST_MATCHED_AT, MATCH_COUNT, CREATED_AT or UPDATED_AT. Defaults to NAME.") @QueryParam("order_column") @Nullable String orderColumnParam,
                            @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                            @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                            @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (limit < 0 || limit > MAXIMUM_PAGE_SIZE || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Filters filters = parseFilters(filtersParameter, sc);

        RecognitionExclusions.OrderColumn orderColumn = RecognitionExclusions.OrderColumn.NAME;
        OrderDirection orderDirection = OrderDirection.ASC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = RecognitionExclusions.OrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        RecognitionExclusions exclusions = nzyme.getAssetsManager().recognition().exclusions();
        Optional<DeviceDefinitions> catalog = nzyme.getAssetsManager().recognition().catalog();

        long total = exclusions.count(filters, organizationId, tenantId);
        List<DeviceRecognitionExclusionResponse> result = Lists.newArrayList();
        for (RecognitionExclusionEntry exclusion : exclusions.findAll(
                filters, orderColumn, orderDirection, limit, offset, organizationId, tenantId)) {
            result.add(toResponse(exclusion, catalog, organizationId, tenantId, false));
        }

        return Response.ok(DeviceRecognitionExclusionsListResponse.create(total, result)).build();
    }

    @GET
    @Path("/show/{exclusion_uuid}")
    @Operation(operationId = "findDeviceRecognitionExclusion", summary = "Get a device recognition exclusion",
            description = "Returns one exclusion, including which known assets it currently covers.")
    @ApiResponse(responseCode = "200", description = "Exclusion found.",
            content = @Content(schema = @Schema(implementation = DeviceRecognitionExclusionResponse.class)))
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response findOne(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                            @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<RecognitionExclusionEntry> exclusion = nzyme.getAssetsManager().recognition().exclusions()
                .find(exclusionUuid, organizationId, tenantId);
        if (exclusion.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(toResponse(exclusion.get(), nzyme.getAssetsManager().recognition().catalog(),
                organizationId, tenantId)).build();
    }

    @POST
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/preview")
    @Operation(operationId = "previewDeviceRecognitionExclusion", summary = "Preview which known assets an exclusion would cover",
            description = "Validates the criteria and returns the known assets they match, without saving "
                    + "anything. Criteria with a segment are checked against a limited number of the most recently "
                    + "seen assets. Requires the ethernet_assets_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Impact calculated.",
            content = @Content(schema = @Schema(implementation = DeviceRecognitionExclusionImpactResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid criteria. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response preview(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                            @RequestBody(description = "The criteria. Name and description are ignored.", required = true, content = @Content(mediaType = "application/json"))
                            DeviceRecognitionExclusionRequest req) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        RecognitionExclusionMatcher matcher;
        try {
            matcher = validateCriteria(req, organizationId, tenantId, null).matcher();
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        RecognitionExclusions.Impact impact = nzyme.getAssetsManager().recognition().exclusions()
                .calculateImpact(matcher, organizationId, tenantId);

        return Response.ok(toResponse(impact, organizationId, tenantId)).build();
    }

    @POST
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}")
    @Operation(operationId = "createDeviceRecognitionExclusion", summary = "Create a device recognition exclusion",
            description = "Creates an exclusion. The assets of the tenant are evaluated again with the next "
                    + "recognition run. Requires the ethernet_assets_manage feature permission.")
    @ApiResponse(responseCode = "201", description = "Exclusion created.",
            content = @Content(schema = @Schema(implementation = DeviceRecognitionExclusionResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid name or criteria. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response create(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                           @RequestBody(description = "The exclusion.", required = true, content = @Content(mediaType = "application/json"))
                           DeviceRecognitionExclusionRequest req) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        String name;
        String description;
        RecognitionExclusions.Criteria criteria;
        try {
            name = validateName(req.name());
            description = validateDescription(req.description());
            criteria = validateCriteria(req, organizationId, tenantId, null);
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        AuthenticatedUser user = getAuthenticatedUser(sc);

        RecognitionExclusionEntry created = nzyme.getAssetsManager().recognition().exclusions().create(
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
                .entity(toResponse(created, nzyme.getAssetsManager().recognition().catalog(), organizationId, tenantId))
                .build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}")
    @Operation(operationId = "updateDeviceRecognitionExclusion", summary = "Update a device recognition exclusion",
            description = "Replaces name, description, enabled state and all criteria of an exclusion. The assets "
                    + "of the tenant are evaluated again with the next recognition run. Requires the "
                    + "ethernet_assets_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Exclusion updated.",
            content = @Content(schema = @Schema(implementation = DeviceRecognitionExclusionResponse.class)))
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid name or criteria. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response update(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                           @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid,
                           @RequestBody(description = "The new exclusion data.", required = true, content = @Content(mediaType = "application/json"))
                           DeviceRecognitionExclusionRequest req) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        RecognitionExclusions exclusions = nzyme.getAssetsManager().recognition().exclusions();

        Optional<RecognitionExclusionEntry> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        String name;
        String description;
        RecognitionExclusions.Criteria criteria;
        try {
            name = validateName(req.name());
            description = validateDescription(req.description());
            criteria = validateCriteria(req, organizationId, tenantId, existing.get());
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        exclusions.update(
                existing.get(),
                name,
                description,
                req.enabled() == null ? existing.get().enabled() : req.enabled(),
                criteria
        );

        Optional<RecognitionExclusionEntry> updated = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (updated.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(toResponse(updated.get(), nzyme.getAssetsManager().recognition().catalog(),
                organizationId, tenantId)).build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}/enabled/{enabled}")
    @Operation(operationId = "setDeviceRecognitionExclusionEnabled", summary = "Enable or disable a device recognition exclusion",
            description = "A disabled exclusion is kept but no longer applied. Requires the ethernet_assets_manage "
                    + "feature permission.")
    @ApiResponse(responseCode = "200", description = "Exclusion updated.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response setEnabled(@Parameter(hidden = true) @Context SecurityContext sc,
                               @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                               @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                               @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid,
                               @Parameter(description = "true or false.") @PathParam("enabled") boolean enabled) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        RecognitionExclusions exclusions = nzyme.getAssetsManager().recognition().exclusions();

        Optional<RecognitionExclusionEntry> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        exclusions.setEnabled(existing.get(), enabled);

        return Response.ok().build();
    }

    @DELETE
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/show/{exclusion_uuid}")
    @Operation(operationId = "deleteDeviceRecognitionExclusion", summary = "Delete a device recognition exclusion",
            description = "Deletes an exclusion. The assets it covered are recognized and can raise alerts again. "
                    + "Requires the ethernet_assets_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Exclusion deleted.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Exclusion, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response delete(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                           @Parameter(description = "Exclusion UUID.") @PathParam("exclusion_uuid") UUID exclusionUuid) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        RecognitionExclusions exclusions = nzyme.getAssetsManager().recognition().exclusions();

        Optional<RecognitionExclusionEntry> existing = exclusions.find(exclusionUuid, organizationId, tenantId);
        if (existing.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        exclusions.delete(existing.get());

        return Response.ok().build();
    }

    // What a stored exclusion already names is taken as it is: definitions come and go with their releases.
    private RecognitionExclusions.Criteria validateCriteria(DeviceRecognitionExclusionRequest req,
                                                            UUID organizationId,
                                                            UUID tenantId,
                                                            @Nullable RecognitionExclusionEntry stored) {
        RecognitionExclusions.Criteria criteria = new RecognitionExclusions.Criteria(
                req.effect(), req.mac(), req.addressCidr(), req.segmentUuid(), req.definitionIds(), req.categoryIds()
        ).normalized();

        if (criteria.segmentUuid() != null && nzyme.getEthernet().segmentation().segments()
                .find(criteria.segmentUuid(), organizationId, tenantId).isEmpty()) {
            throw new IllegalArgumentException("The segment does not exist.");
        }

        Optional<DeviceDefinitions> catalog = nzyme.getAssetsManager().recognition().catalog();
        if (catalog.isPresent()) {
            boolean alertsOnly = RecognitionExclusionEffect.ALERT.name().equals(criteria.effect());
            boolean sameEffect = stored != null && stored.effect().equals(criteria.effect());

            for (String id : criteria.definitionIds()) {
                if (sameEffect && stored.definitionIds().contains(id)) {
                    continue;
                }

                Optional<DeviceDefinition> definition = catalog.get().definition(id);
                if (definition.isEmpty()) {
                    throw new IllegalArgumentException("The definition [" + id + "] does not exist.");
                }

                if (alertsOnly && !definition.get().vampire()) {
                    throw new IllegalArgumentException("The definition [" + id + "] is no vampire and raises no alerts.");
                }
            }

            for (String id : criteria.categoryIds()) {
                if (sameEffect && stored.categoryIds().contains(id)) {
                    continue;
                }

                if (catalog.get().category(id).isEmpty()) {
                    throw new IllegalArgumentException("The category [" + id + "] does not exist.");
                }

                if (alertsOnly && catalog.get().definitions().stream()
                        .noneMatch(d -> d.vampire() && d.categoryId().equals(id))) {
                    throw new IllegalArgumentException("The category [" + id + "] has no vampires and raises no alerts.");
                }
            }
        }

        return criteria;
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

    private DeviceRecognitionExclusionResponse toResponse(RecognitionExclusionEntry exclusion,
                                                          Optional<DeviceDefinitions> catalog,
                                                          UUID organizationId,
                                                          UUID tenantId) {
        return toResponse(exclusion, catalog, organizationId, tenantId, true);
    }

    private DeviceRecognitionExclusionResponse toResponse(RecognitionExclusionEntry exclusion,
                                                          Optional<DeviceDefinitions> catalog,
                                                          UUID organizationId,
                                                          UUID tenantId,
                                                          boolean withSegmentImpact) {
        DeviceRecognitionExclusionImpactResponse impact = null;
        boolean macIsPrefix = false;
        try {
            RecognitionExclusionMatcher matcher = RecognitionExclusionMatcher.create(exclusion);
            macIsPrefix = matcher.macIsPrefix();
            if (withSegmentImpact || matcher.segment() == null) {
                impact = toResponse(nzyme.getAssetsManager().recognition().exclusions()
                        .calculateImpact(matcher, organizationId, tenantId), organizationId, tenantId);
            }
        } catch (IllegalArgumentException e) {
            // Invalid criteria in the database. The exclusion is shown, but without impact.
        }

        DeviceSegmentReferenceResponse segment = null;
        if (exclusion.segmentUuid() != null) {
            segment = DeviceSegmentReferenceResponse.create(
                    exclusion.segmentUuid(),
                    nzyme.getEthernet().segmentation().segments()
                            .find(exclusion.segmentUuid(), organizationId, tenantId)
                            .map(Segment::name)
                            .orElse(null)
            );
        }

        List<DeviceReferenceResponse> definitions = Lists.newArrayList();
        for (String id : exclusion.definitionIds()) {
            definitions.add(DeviceReferenceResponse.create(
                    id, catalog.flatMap(c -> c.definition(id)).map(DeviceDefinition::name).orElse(null)
            ));
        }

        List<DeviceReferenceResponse> categories = Lists.newArrayList();
        for (String id : exclusion.categoryIds()) {
            categories.add(DeviceReferenceResponse.create(
                    id, catalog.flatMap(c -> c.category(id)).map(DeviceCategory::name).orElse(null)
            ));
        }

        return DeviceRecognitionExclusionResponse.create(
                exclusion.uuid(),
                exclusion.name(),
                exclusion.description(),
                exclusion.enabled(),
                exclusion.effect(),
                exclusion.mac(),
                macIsPrefix,
                exclusion.addressCidr(),
                segment,
                definitions,
                categories,
                exclusion.matchCount(),
                exclusion.lastMatchedAt(),
                impact,
                exclusion.createdByName(),
                exclusion.createdByEmail(),
                exclusion.createdAt(),
                exclusion.updatedAt()
        );
    }

    private DeviceRecognitionExclusionImpactResponse toResponse(RecognitionExclusions.Impact impact,
                                                                UUID organizationId,
                                                                UUID tenantId) {
        List<DeviceRecognitionExclusionMatchedAssetResponse> assets = Lists.newArrayList();
        for (RecognitionExclusions.MatchedAsset a : impact.assets()) {
            assets.add(DeviceRecognitionExclusionMatchedAssetResponse.create(
                    a.uuid(), buildMacResponse(a.mac(), organizationId, tenantId)
            ));
        }

        return DeviceRecognitionExclusionImpactResponse.create(
                impact.matchingAssets(), assets, impact.limited(), RecognitionExclusions.IMPACT_MAX_CHECKED_ASSETS
        );
    }

    private EthernetMacAddressResponse buildMacResponse(String mac, UUID organizationId, UUID tenantId) {
        Optional<MacAddressContextEntry> context = nzyme.getContextService()
                .findMacAddressContext(mac, organizationId, tenantId);
        Optional<AssetEntry> asset = nzyme.getAssetsManager().findAssetByMac(mac, organizationId, tenantId);

        return EthernetMacAddressResponse.create(
                mac,
                nzyme.getOuiService().lookup(mac).orElse(null),
                asset.map(AssetEntry::uuid).orElse(null),
                asset.map(AssetEntry::isActive).orElse(null),
                macContextEntryToResponse(context)
        );
    }

    // A super administrator passes for every pair, also for one that does not exist. Settings and exclusions
    // belong to a tenant that does.
    private boolean tenantAccessible(SecurityContext sc, UUID organizationId, UUID tenantId) {
        return passedTenantDataAccessible(sc, organizationId, tenantId)
                && nzyme.getAuthenticationService().findTenant(tenantId)
                        .filter(tenant -> tenant.organizationUuid().equals(organizationId))
                        .isPresent();
    }

}
