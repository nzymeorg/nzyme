package app.nzyme.core.rest.resources.ethernet;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.db.AssetEntry;
import app.nzyme.core.assets.recognition.DeviceRecognition;
import app.nzyme.core.assets.recognition.RecognitionSettings;
import app.nzyme.core.assets.recognition.VampireFindings;
import app.nzyme.core.assets.recognition.db.RecognitionEntry;
import app.nzyme.core.assets.recognition.db.RecognitionEvidenceEntry;
import app.nzyme.core.assets.recognition.definitions.DeviceCategory;
import app.nzyme.core.assets.recognition.definitions.DeviceDefinition;
import app.nzyme.core.assets.recognition.definitions.DeviceDefinitions;
import app.nzyme.core.assets.recognition.definitions.Indicator;
import app.nzyme.core.assets.recognition.definitions.Observable;
import app.nzyme.core.ethernet.segmentation.Segment;
import app.nzyme.core.context.db.MacAddressContextEntry;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.rest.RestHelpers;
import app.nzyme.core.rest.TapDataHandlingResource;
import app.nzyme.core.rest.requests.DeviceAlertingRequest;
import app.nzyme.core.rest.responses.ethernet.EthernetMacAddressResponse;
import app.nzyme.core.rest.responses.ethernet.assets.recognition.*;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.rest.responses.shared.HistogramValueStructureResponse;
import app.nzyme.core.rest.responses.shared.HistogramValueType;
import app.nzyme.core.rest.responses.shared.ThreeColumnTableHistogramResponse;
import app.nzyme.core.rest.responses.shared.ThreeColumnTableHistogramValueResponse;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.FilterMatcher;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.plugin.rest.security.PermissionLevel;
import app.nzyme.plugin.rest.security.RESTSecured;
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
import org.joda.time.DateTime;

import java.util.*;

@Path("/api/ethernet/assets/recognition")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Device Recognition", description = "Device recognition tells what an asset likely is, like its "
        + "operating system or that it is a KVM over IP device. It compares what Nzyme recorded of an asset with "
        + "device definitions that Nzyme Connect provides. Definitions are organized in categories and can be "
        + "switched off. Definitions of devices that are commonly unwanted are called vampires and can raise alerts.")
public class DeviceRecognitionResource extends TapDataHandlingResource {

    private static final String MANAGE_PERMISSION = "ethernet_assets_manage";
    private static final String MONITORING_PERMISSION = "ethernet_monitoring_manage";

    private static final int MAXIMUM_PAGE_SIZE = 250;
    private static final int MAXIMUM_QUERY_LENGTH = 128;
    private static final int ENDED_RECOGNITIONS = 25;

    @Inject
    private NzymeNode nzyme;

    @GET
    @Path("/status")
    @Operation(operationId = "getDeviceRecognitionStatus", summary = "Get the state of device recognition",
            description = "Returns whether device definitions are available on this node, their version and size, "
                    + "how many assets of the tenant wait to be evaluated and when one was evaluated last.")
    @ApiResponse(responseCode = "200", description = "Status found.",
            content = @Content(schema = @Schema(implementation = DeviceRecognitionStatusResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response status(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                           @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        DeviceRecognition recognition = nzyme.getAssetsManager().recognition();
        Optional<DeviceDefinitions> catalog = recognition.catalog();
        DeviceRecognition.Backlog backlog = recognition.backlog(organizationId, tenantId);

        int vampires = 0;
        if (catalog.isPresent()) {
            for (DeviceDefinition definition : catalog.get().definitions()) {
                if (definition.vampire()) {
                    vampires++;
                }
            }
        }

        return Response.ok(DeviceRecognitionStatusResponse.create(
                catalog.isPresent(),
                catalog.map(DeviceDefinitions::versionHash).orElse(null),
                getAuthenticatedUser(sc).isSuperAdministrator() ? catalog.map(DeviceDefinitions::level).orElse(null) : null,
                recognition.loadedAt().orElse(null),
                catalog.map(c -> c.definitions().size()).orElse(0),
                catalog.map(c -> c.categories().size()).orElse(0),
                vampires,
                catalog.map(DeviceDefinitions::skippedDefinitions).orElse(0),
                catalog.isPresent() ? backlog.dueAssets() : 0,
                catalog.isPresent() ? backlog.oldestDueSince() : null,
                recognition.lastEvaluatedAt(organizationId, tenantId).orElse(null),
                recognition.lastRunAt().orElse(null)
        )).build();
    }

    @GET
    @Path("/categories")
    @Operation(operationId = "findDeviceCategories", summary = "List device categories",
            description = "Returns all categories of the device definitions with the settings of the tenant and "
                    + "the number of assets currently recognized in each. The list is empty when no definitions "
                    + "are available.")
    @ApiResponse(responseCode = "200", description = "Categories found.",
            content = @Content(schema = @Schema(implementation = DeviceCategoriesListResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response categories(@Parameter(hidden = true) @Context SecurityContext sc,
                               @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                               @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        DeviceRecognition recognition = nzyme.getAssetsManager().recognition();
        Optional<DeviceDefinitions> catalog = recognition.catalog();
        if (catalog.isEmpty()) {
            return Response.ok(DeviceCategoriesListResponse.create(List.of())).build();
        }

        TenantView view = new TenantView(organizationId, tenantId);
        Map<String, Long> recognizedByCategory = recognition.countActiveByCategory(organizationId, tenantId);

        List<DeviceCategoryResponse> result = new ArrayList<>();
        for (DeviceCategory category : catalog.get().categories()) {
            int definitions = 0;
            int vampires = 0;
            for (DeviceDefinition definition : catalog.get().definitions()) {
                if (definition.categoryId().equals(category.id())) {
                    definitions++;
                    vampires += definition.vampire() ? 1 : 0;
                }
            }

            RecognitionSettings.Setting setting = view.settings.of(RecognitionSettings.TargetType.CATEGORY, category.id());

            result.add(DeviceCategoryResponse.create(
                    category.id(),
                    category.name(),
                    category.description(),
                    category.exclusive(),
                    definitions,
                    vampires,
                    view.settings.categoryEnabled(category.id()),
                    recognizedByCategory.getOrDefault(category.id(), 0L),
                    view.alerting(setting == null || setting.alertEnabled() == null
                            ? RecognitionSettings.Alerting.OFF
                            : new RecognitionSettings.Alerting(setting.alertEnabled(),
                            setting.alertScope() == null ? RecognitionSettings.AlertScope.ALL : setting.alertScope(),
                            setting.alertSegments(), false),
                            setting == null ? null : setting.alertEnabled())
            ));
        }

        result.sort(Comparator.comparing(c -> c.name().toLowerCase()));

        return Response.ok(DeviceCategoriesListResponse.create(result)).build();
    }

    @GET
    @Path("/definitions")
    @Operation(operationId = "findDeviceDefinitions", summary = "List device definitions",
            description = "Returns the device definitions that Nzyme Connect provides, with the settings of the "
                    + "tenant and the number of assets currently recognized as each. Sorted by category and name "
                    + "unless a sorting column is passed. The list is empty when no definitions are available. "
                    + "Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Definitions found.",
            content = @Content(schema = @Schema(implementation = DeviceDefinitionsListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Page size above 250, negative offset, a search text of more than 128 characters, invalid filters, or unknown sorting column or direction.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response definitions(@Parameter(hidden = true) @Context SecurityContext sc,
                                @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                @Parameter(description = "Only definitions of this category ID.") @QueryParam("category") @Nullable String category,
                                @Parameter(description = "Only vampire definitions.") @QueryParam("vampires_only") boolean vampiresOnly,
                                @Parameter(description = "Only definitions whose name, vendor or ID contains this text.") @QueryParam("query") @Nullable String query,
                                @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder. Fields: name, category, vendor, is_vampire, recognition_enabled, recognized_assets.") @QueryParam("filters") @Nullable String filtersParameter,
                                @Parameter(description = "Column to sort by: name, category, vendor, vampire, recognized_assets or recognition.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                @Parameter(description = "Page size, at most 250.") @QueryParam("limit") int limit,
                                @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (limit < 1 || limit > MAXIMUM_PAGE_SIZE || offset < 0
                || (query != null && query.length() > MAXIMUM_QUERY_LENGTH)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Optional<DeviceDefinitions> catalog = nzyme.getAssetsManager().recognition().catalog();
        if (catalog.isEmpty()) {
            return Response.ok(DeviceDefinitionsListResponse.create(0, List.of())).build();
        }

        DefinitionOrder order = null;
        OrderDirection direction = OrderDirection.ASC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                order = DefinitionOrder.valueOf(orderColumnParam.toUpperCase());
                direction = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        FilterMatcher filters;
        try {
            filters = FilterMatcher.of(parseFilters(filtersParameter, sc), DEFINITION_FILTER_FIELDS);
        } catch (IllegalArgumentException e) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        String needle = query == null || query.isBlank() ? null : query.trim().toLowerCase();
        TenantView view = new TenantView(organizationId, tenantId);

        List<DeviceDefinitionResponse> rows = new ArrayList<>();
        for (DeviceDefinition definition : catalog.get().definitions()) {
            if (category != null && !category.isBlank() && !definition.categoryId().equals(category)) {
                continue;
            }

            if (vampiresOnly && !definition.vampire()) {
                continue;
            }

            if (needle != null && !definition.name().toLowerCase().contains(needle)
                    && !definition.id().contains(needle)
                    && (definition.vendor() == null || !definition.vendor().toLowerCase().contains(needle))) {
                continue;
            }

            rows.add(toResponse(catalog.get(), definition, view));
        }

        List<DeviceDefinitionResponse> matching = new ArrayList<>();
        try {
            filters.prepare(nzyme.getDatabase(), field -> rows.stream()
                    .map(row -> definitionFilterValue(row, field) instanceof String text ? text : null)
                    .toList());

            for (DeviceDefinitionResponse row : rows) {
                if (filters.matches(field -> definitionFilterValue(row, field))) {
                    matching.add(row);
                }
            }
        } catch (IllegalArgumentException e) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Comparator<DeviceDefinitionResponse> byName = Comparator
                .comparing((DeviceDefinitionResponse d) -> d.name().toLowerCase())
                .thenComparing(DeviceDefinitionResponse::id);
        Comparator<DeviceDefinitionResponse> byCategory = Comparator
                .comparing((DeviceDefinitionResponse d) -> d.category().name().toLowerCase());

        if (order == null) {
            matching.sort(byCategory.thenComparing(byName));
        } else {
            Comparator<DeviceDefinitionResponse> by = switch (order) {
                case NAME -> byName;
                case CATEGORY -> byCategory;
                case VENDOR -> Comparator.comparing((DeviceDefinitionResponse d) ->
                        d.vendor() == null ? "" : d.vendor().toLowerCase());
                case VAMPIRE -> Comparator.comparing(DeviceDefinitionResponse::vampire);
                case RECOGNIZED_ASSETS -> Comparator.comparingLong(DeviceDefinitionResponse::recognizedAssets);
                case RECOGNITION -> Comparator.comparing((DeviceDefinitionResponse d) ->
                        d.enabled() && d.categoryEnabled());
            };

            matching.sort((direction == OrderDirection.DESC ? by.reversed() : by).thenComparing(byName));
        }

        List<DeviceDefinitionResponse> page = new ArrayList<>();
        for (int i = offset; i < matching.size() && page.size() < limit; i++) {
            page.add(matching.get(i));
        }

        return Response.ok(DeviceDefinitionsListResponse.create(matching.size(), page)).build();
    }

    @GET
    @Path("/definitions/show/{definition_id}")
    @Operation(operationId = "findDeviceDefinition", summary = "Get a device definition",
            description = "Returns one definition with its indicators: what Nzyme looks for to recognize the device. "
                    + "The indicators are left out, and indicators_readable is false, for users without the "
                    + "ethernet_assets_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Definition found.",
            content = @Content(schema = @Schema(implementation = DeviceDefinitionDetailsResponse.class)))
    @ApiResponse(responseCode = "404", description = "Definition, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response definition(@Parameter(hidden = true) @Context SecurityContext sc,
                               @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                               @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                               @Parameter(description = "Definition ID.") @PathParam("definition_id") String definitionId) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<DeviceDefinitions> catalog = nzyme.getAssetsManager().recognition().catalog();
        Optional<DeviceDefinition> definition = catalog.flatMap(c -> c.definition(definitionId));
        if (definition.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        boolean indicatorsReadable = userHasPermission(getAuthenticatedUser(sc), MANAGE_PERMISSION);

        List<DeviceIndicatorResponse> indicators = new ArrayList<>();
        for (Indicator indicator : indicatorsReadable ? definition.get().indicators() : List.<Indicator>of()) {
            indicators.add(DeviceIndicatorResponse.create(
                    indicator.id(),
                    indicator.observable().key(),
                    indicator.observable().title(),
                    indicator.observable() == Observable.DOMAIN ? "DOMAIN" : indicator.match().name(),
                    indicator.values(),
                    indicator.weight(),
                    indicator.required(),
                    indicator.description()
            ));
        }

        List<DeviceReferenceResponse> ancestors = new ArrayList<>();
        for (DeviceDefinition ancestor : catalog.get().ancestors(definitionId)) {
            ancestors.add(DeviceReferenceResponse.create(ancestor.id(), ancestor.name()));
        }

        List<DeviceReferenceResponse> children = new ArrayList<>();
        for (DeviceDefinition other : catalog.get().definitions()) {
            if (definitionId.equals(other.parentId())) {
                children.add(DeviceReferenceResponse.create(other.id(), other.name()));
            }
        }
        children.sort(Comparator.comparing(c -> c.name() == null ? "" : c.name().toLowerCase()));

        return Response.ok(DeviceDefinitionDetailsResponse.create(
                toResponse(catalog.get(), definition.get(), new TenantView(organizationId, tenantId)),
                definition.get().threshold(),
                definition.get().evidenceWindowDays(),
                indicatorsReadable,
                indicators,
                ancestors,
                children
        )).build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/definitions/show/{definition_id}/enabled/{enabled}")
    @Operation(operationId = "setDeviceDefinitionEnabled", summary = "Switch a device definition on or off",
            description = "Assets are no longer recognized as a definition that is switched off. All assets of the "
                    + "tenant are evaluated again. Requires the ethernet_assets_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Definition updated.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Definition, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response setDefinitionEnabled(@Parameter(hidden = true) @Context SecurityContext sc,
                                         @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                         @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                         @Parameter(description = "Definition ID.") @PathParam("definition_id") String definitionId,
                                         @Parameter(description = "true or false.") @PathParam("enabled") boolean enabled) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        DeviceRecognition recognition = nzyme.getAssetsManager().recognition();
        if (recognition.catalog().flatMap(c -> c.definition(definitionId)).isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        recognition.settings().setRecognitionEnabled(organizationId, tenantId,
                RecognitionSettings.TargetType.DEFINITION, definitionId, enabled);
        recognition.markAllDue(organizationId, tenantId);

        return Response.ok().build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/categories/show/{category_id}/enabled/{enabled}")
    @Operation(operationId = "setDeviceCategoryEnabled", summary = "Switch a device category on or off",
            description = "Assets are no longer recognized as any definition of a category that is switched off. "
                    + "All assets of the tenant are evaluated again. Requires the ethernet_assets_manage feature "
                    + "permission.")
    @ApiResponse(responseCode = "200", description = "Category updated.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Category, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response setCategoryEnabled(@Parameter(hidden = true) @Context SecurityContext sc,
                                       @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                       @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                       @Parameter(description = "Category ID.") @PathParam("category_id") String categoryId,
                                       @Parameter(description = "true or false.") @PathParam("enabled") boolean enabled) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        DeviceRecognition recognition = nzyme.getAssetsManager().recognition();
        if (recognition.catalog().flatMap(c -> c.category(categoryId)).isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        recognition.settings().setRecognitionEnabled(organizationId, tenantId,
                RecognitionSettings.TargetType.CATEGORY, categoryId, enabled);
        recognition.markAllDue(organizationId, tenantId);

        return Response.ok().build();
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION, MONITORING_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/definitions/show/{definition_id}/alerting")
    @Operation(operationId = "setDeviceDefinitionAlerting", summary = "Set the alerting of a vampire definition",
            description = "Decides whether assets recognized as this vampire raise an alert, everywhere or only in "
                    + "selected segments. Without a setting of its own, a definition follows its category. "
                    + "Requires the ethernet_assets_manage and the ethernet_monitoring_manage feature permission.")
    @ApiResponse(responseCode = "200", description = "Alerting updated.", content = @Content)
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Definition, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The definition is no vampire, or the scope or segments are invalid. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response setDefinitionAlerting(@Parameter(hidden = true) @Context SecurityContext sc,
                                          @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                          @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                          @Parameter(description = "Definition ID.") @PathParam("definition_id") String definitionId,
                                          @RequestBody(description = "The alerting.", required = true, content = @Content(mediaType = "application/json"))
                                          DeviceAlertingRequest req) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<DeviceDefinition> definition = nzyme.getAssetsManager().recognition().catalog()
                .flatMap(c -> c.definition(definitionId));
        if (definition.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (!definition.get().vampire()) {
            return unprocessable("Only vampire definitions can raise alerts.");
        }

        return setAlerting(organizationId, tenantId, RecognitionSettings.TargetType.DEFINITION, definitionId, req);
    }

    @PUT
    @RESTSecured(value = PermissionLevel.ANY, featurePermissions = { MANAGE_PERMISSION, MONITORING_PERMISSION })
    @Path("/organization/{organization_id}/tenant/{tenant_id}/categories/show/{category_id}/alerting")
    @Operation(operationId = "setDeviceCategoryAlerting", summary = "Set the alerting of a category of vampires",
            description = "Decides whether assets recognized as any vampire of this category raise an alert, "
                    + "including vampires that are added to the category later. Definitions with a setting of "
                    + "their own keep it. Requires the ethernet_assets_manage and the ethernet_monitoring_manage "
                    + "feature permission.")
    @ApiResponse(responseCode = "200", description = "Alerting updated.", content = @Content)
    @ApiResponse(responseCode = "400", description = "Missing request body.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Category, organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The scope or segments are invalid. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response setCategoryAlerting(@Parameter(hidden = true) @Context SecurityContext sc,
                                        @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                        @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                        @Parameter(description = "Category ID.") @PathParam("category_id") String categoryId,
                                        @RequestBody(description = "The alerting.", required = true, content = @Content(mediaType = "application/json"))
                                        DeviceAlertingRequest req) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (nzyme.getAssetsManager().recognition().catalog().flatMap(c -> c.category(categoryId)).isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        return setAlerting(organizationId, tenantId, RecognitionSettings.TargetType.CATEGORY, categoryId, req);
    }

    @GET
    @Path("/vampires")
    @Operation(operationId = "findVampireFindings", summary = "List vampire findings",
            description = "Returns the findings of assets that were recognized as a vampire and were on the "
                    + "network in the time range. There is one finding per asset and vampire. A finding stays when "
                    + "its recognition ends, with the reason, and is continued when the asset is recognized as the "
                    + "same vampire again. Every active finding says what the alerting of the tenant makes of it. "
                    + "Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Findings found.",
            content = @Content(schema = @Schema(implementation = RecognizedVampiresListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Page size above 250, negative offset, or unknown sorting column or direction.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response vampires(@Parameter(hidden = true) @Context SecurityContext sc,
                             @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                             @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                             @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") String timeRangeParameter,
                             @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder. Fields: mac, hostname, vampire, category, vendor, is_recognized.") @QueryParam("filters") String filtersParameter,
                             @Parameter(description = "Sorting column: first_seen (default), last_seen, mac, vampire or category.") @QueryParam("order_column") @Nullable String orderColumnParam,
                             @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                             @Parameter(description = "Page size, at most 250.") @QueryParam("limit") int limit,
                             @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (limit < 1 || limit > MAXIMUM_PAGE_SIZE || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        VampireFindings.Order order = VampireFindings.Order.FIRST_SEEN;
        OrderDirection direction = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                order = VampireFindings.Order.valueOf(orderColumnParam.toUpperCase());
                direction = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);
        VampireFindings findings = nzyme.getAssetsManager().recognition().vampireFindings();

        List<RecognizedVampireResponse> vampires = new ArrayList<>();
        for (VampireFindings.Finding f : findings.findAll(organizationId, tenantId, timeRange, filters, order,
                direction, limit, offset)) {
            Optional<MacAddressContextEntry> context = nzyme.getContextService().findMacAddressContext(
                    f.mac(), organizationId, tenantId);

            vampires.add(RecognizedVampireResponse.create(
                    f.uuid(),
                    f.assetUuid(),
                    macOf(f, context),
                    context.map(MacAddressContextEntry::name).orElse(null),
                    f.hostname(),
                    DeviceReferenceResponse.create(f.definitionId(), f.definitionName()),
                    DeviceReferenceResponse.create(f.categoryId(), f.categoryName()),
                    f.vendor(),
                    f.score(),
                    f.firstSeenAt(),
                    f.lastSeenAt(),
                    f.endedAt(),
                    f.endReason(),
                    f.alerting() == null ? null : f.alerting().name()
            ));
        }

        return Response.ok(RecognizedVampiresListResponse.create(
                nzyme.getAssetsManager().recognition().catalog().isPresent(),
                findings.count(organizationId, tenantId, timeRange, filters),
                vampires
        )).build();
    }

    private EthernetMacAddressResponse macOf(VampireFindings.Finding finding, Optional<MacAddressContextEntry> context) {
        return EthernetMacAddressResponse.create(finding.mac(), nzyme.getOuiService().lookup(finding.mac()).orElse(null),
                finding.assetUuid(), finding.assetActive(), RestHelpers.macContextEntryToResponse(context));
    }

    @GET
    @Path("/vampires/active/histogram")
    @Operation(operationId = "findActiveVampiresHistogram", summary = "Get the active vampire count histogram",
            description = "Returns the number of assets that were recorded while they were recognized as a "
                    + "vampire, per time bucket. The response is an object that maps each bucket timestamp to a "
                    + "count. Buckets are hours, or days for time ranges of more than 60 days. Buckets before "
                    + "the first one with a vampire are left out.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = Object.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response activeVampiresHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                            @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") String timeRangeParameter) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(nzyme.getAssetsManager().recognition().vampireFindings().activeHistogram(
                organizationId, tenantId, parseTimeRangeQueryParameter(timeRangeParameter))).build();
    }

    @GET
    @Path("/vampires/newest/histogram")
    @Operation(operationId = "findNewestVampireFindings", summary = "List the newest vampire findings",
            description = "Returns the vampire findings that were made for the first time in the time range, "
                    + "most recent first, as a table of MAC address, vampire and the time of the finding. Results "
                    + "are paginated.")
    @ApiResponse(responseCode = "200", description = "Findings found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "Page size above 250 or negative offset.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response newestVampires(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                   @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                   @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") String timeRangeParameter,
                                   @Parameter(description = "JSON encoded filter definition, with the fields of the list of vampire findings.") @QueryParam("filters") String filtersParameter,
                                   @Parameter(description = "Page size, at most 250.") @QueryParam("limit") int limit,
                                   @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (limit < 1 || limit > MAXIMUM_PAGE_SIZE || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);
        VampireFindings findings = nzyme.getAssetsManager().recognition().vampireFindings();

        return Response.ok(ThreeColumnTableHistogramResponse.create(
                findings.countNewest(organizationId, tenantId, timeRange, filters),
                false,
                histogram(findings.findNewest(organizationId, tenantId, timeRange, filters, limit, offset),
                        organizationId, tenantId, VampireFindings.Finding::firstSeenAt)
        )).build();
    }

    @GET
    @Path("/vampires/disappeared/histogram")
    @Operation(operationId = "findDisappearedVampireFindings", summary = "List vampires that recently disappeared",
            description = "Returns the vampire findings of the time range that are no longer there, because the "
                    + "finding ended or the asset is not active, ordered by the time the asset was last seen, most "
                    + "recent first, as a table of MAC address, vampire and last seen time. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Findings found.",
            content = @Content(schema = @Schema(implementation = ThreeColumnTableHistogramResponse.class)))
    @ApiResponse(responseCode = "400", description = "Page size above 250 or negative offset.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response disappearedVampires(@Parameter(hidden = true) @Context SecurityContext sc,
                                        @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                        @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                        @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") String timeRangeParameter,
                                        @Parameter(description = "JSON encoded filter definition, with the fields of the list of vampire findings.") @QueryParam("filters") String filtersParameter,
                                        @Parameter(description = "Page size, at most 250.") @QueryParam("limit") int limit,
                                        @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (limit < 1 || limit > MAXIMUM_PAGE_SIZE || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);
        VampireFindings findings = nzyme.getAssetsManager().recognition().vampireFindings();

        return Response.ok(ThreeColumnTableHistogramResponse.create(
                findings.countDisappeared(organizationId, tenantId, timeRange, filters),
                false,
                histogram(findings.findDisappeared(organizationId, tenantId, timeRange, filters, limit, offset),
                        organizationId, tenantId, VampireFindings.Finding::lastSeenAt)
        )).build();
    }

    private List<ThreeColumnTableHistogramValueResponse> histogram(List<VampireFindings.Finding> findings,
                                                                   UUID organizationId, UUID tenantId,
                                                                   java.util.function.Function<VampireFindings.Finding, DateTime> time) {
        List<ThreeColumnTableHistogramValueResponse> rows = new ArrayList<>();
        for (VampireFindings.Finding f : findings) {
            Optional<MacAddressContextEntry> context = nzyme.getContextService().findMacAddressContext(
                    f.mac(), organizationId, tenantId);

            rows.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(f.mac(), HistogramValueType.ETHERNET_MAC, macOf(f, context)),
                    HistogramValueStructureResponse.create(f.definitionName(), HistogramValueType.GENERIC, null),
                    HistogramValueStructureResponse.create(time.apply(f), HistogramValueType.DATETIME, null),
                    f.mac() + " " + f.definitionName()
            ));
        }

        return rows;
    }

    @GET
    @Path("/assets/show/{asset_id}")
    @Operation(operationId = "findRecognitionsOfAsset", summary = "Get what an asset is recognized as",
            description = "Returns the devices the asset is currently recognized as, each with the evidence it "
                    + "rests on, and the 25 most recent recognitions that ended.")
    @ApiResponse(responseCode = "200", description = "Recognitions found.",
            content = @Content(schema = @Schema(implementation = AssetRecognitionsResponse.class)))
    @ApiResponse(responseCode = "404", description = "Asset not found, or organization or tenant not accessible by the calling user.", content = @Content)
    public Response ofAsset(@Parameter(hidden = true) @Context SecurityContext sc,
                            @Parameter(description = "Asset UUID.") @PathParam("asset_id") UUID assetId,
                            @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                            @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId) {
        if (!tenantAccessible(sc, organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<AssetEntry> asset = nzyme.getAssetsManager().findAsset(assetId, organizationId, tenantId);
        if (asset.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        DeviceRecognition recognition = nzyme.getAssetsManager().recognition();

        List<AssetRecognitionResponse> active = new ArrayList<>();
        for (RecognitionEntry entry : recognition.findActiveOfAsset(organizationId, tenantId, asset.get().mac())) {
            active.add(toResponse(entry));
        }

        List<AssetRecognitionResponse> ended = new ArrayList<>();
        for (RecognitionEntry entry : recognition.findEndedOfAsset(organizationId, tenantId, asset.get().mac(),
                ENDED_RECOGNITIONS)) {
            ended.add(toResponse(entry));
        }

        Optional<DeviceRecognition.EvaluationState> state = recognition.evaluationStateOf(
                organizationId, tenantId, asset.get().mac());

        return Response.ok(AssetRecognitionsResponse.create(
                recognition.catalog().isPresent(),
                active,
                ended,
                state.map(DeviceRecognition.EvaluationState::evaluatedAt).orElse(null),
                state.map(DeviceRecognition.EvaluationState::due).orElse(true),
                state.map(DeviceRecognition.EvaluationState::forwards).orElse(false),
                ENDED_RECOGNITIONS
        )).build();
    }

    private Response setAlerting(UUID organizationId, UUID tenantId, RecognitionSettings.TargetType type,
                                 String targetId, DeviceAlertingRequest req) {
        RecognitionSettings.AlertScope scope = RecognitionSettings.AlertScope.ALL;
        if (req.scope() != null && !req.scope().isBlank()) {
            try {
                scope = RecognitionSettings.AlertScope.valueOf(req.scope().trim().toUpperCase());
            } catch (IllegalArgumentException e) {
                return unprocessable("The scope must be ALL or SEGMENTS.");
            }
        }

        List<UUID> segments = new ArrayList<>();
        if (scope == RecognitionSettings.AlertScope.SEGMENTS && req.segments() != null) {
            for (UUID segment : req.segments()) {
                if (segment == null
                        || nzyme.getEthernet().segmentation().segments().find(segment, organizationId, tenantId).isEmpty()) {
                    return unprocessable("A selected segment does not exist.");
                }
                segments.add(segment);
            }
        }

        try {
            nzyme.getAssetsManager().recognition().settings()
                    .setAlerting(organizationId, tenantId, type, targetId, req.enabled(), scope, segments);
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        return Response.ok().build();
    }

    private static Response unprocessable(String message) {
        return Response.status(422).entity(ErrorResponse.create(message)).build();
    }

    private static String categoryName(DeviceDefinitions catalog, DeviceDefinition definition) {
        return catalog.category(definition.categoryId()).map(DeviceCategory::name).orElse(definition.categoryId());
    }

    private enum DefinitionOrder {
        NAME, CATEGORY, VENDOR, VAMPIRE, RECOGNIZED_ASSETS, RECOGNITION
    }

    @Nullable
    private static Object definitionFilterValue(DeviceDefinitionResponse row, String field) {
        return switch (field) {
            case "name" -> row.name();
            case "category" -> row.category().name();
            case "vendor" -> row.vendor();
            case "is_vampire" -> row.vampire();
            case "recognition_enabled" -> row.enabled() && row.categoryEnabled();
            case "recognized_assets" -> row.recognizedAssets();
            default -> null;
        };
    }

    private static final Map<String, FilterMatcher.Type> DEFINITION_FILTER_FIELDS = Map.of(
            "name", FilterMatcher.Type.STRING,
            "category", FilterMatcher.Type.STRING,
            "vendor", FilterMatcher.Type.STRING,
            "is_vampire", FilterMatcher.Type.BOOLEAN,
            "recognition_enabled", FilterMatcher.Type.BOOLEAN,
            "recognized_assets", FilterMatcher.Type.NUMBER
    );

    private class TenantView {

        private final RecognitionSettings.TenantSettings settings;
        private final Map<String, Long> counts;
        private final Map<UUID, String> segmentNames = new HashMap<>();

        TenantView(UUID organizationId, UUID tenantId) {
            DeviceRecognition recognition = nzyme.getAssetsManager().recognition();
            this.settings = recognition.settings().load(organizationId, tenantId);
            this.counts = recognition.countActiveByDefinition(organizationId, tenantId);

            for (Segment segment : nzyme.getEthernet().segmentation().segments().findAll(organizationId, tenantId)) {
                segmentNames.put(segment.uuid(), segment.name());
            }
        }

        DeviceAlertingResponse alerting(RecognitionSettings.Alerting alerting, @Nullable Boolean ownSetting) {
            List<DeviceSegmentReferenceResponse> segments = new ArrayList<>();
            for (UUID segment : alerting.segments()) {
                segments.add(DeviceSegmentReferenceResponse.create(segment, segmentNames.get(segment)));
            }

            return DeviceAlertingResponse.create(alerting.enabled(), alerting.scope().name(), segments,
                    alerting.inherited(), ownSetting);
        }

    }

    private DeviceDefinitionResponse toResponse(DeviceDefinitions catalog, DeviceDefinition definition, TenantView view) {
        RecognitionSettings.Setting own = view.settings.of(RecognitionSettings.TargetType.DEFINITION, definition.id());
        Optional<DeviceDefinition> parent = catalog.definition(definition.parentId());

        return DeviceDefinitionResponse.create(
                definition.id(),
                definition.name(),
                DeviceReferenceResponse.create(definition.categoryId(), categoryName(catalog, definition)),
                definition.vendor(),
                parent.map(p -> DeviceReferenceResponse.create(p.id(), p.name())).orElse(null),
                definition.description(),
                definition.vampire(),
                definition.vampireReason(),
                view.settings.definitionEnabled(definition.id()),
                view.settings.categoryEnabled(definition.categoryId()),
                view.counts.getOrDefault(definition.id(), 0L),
                view.alerting(view.settings.alerting(definition.id(), definition.categoryId()),
                        own == null ? null : own.alertEnabled())
        );
    }

    private static AssetRecognitionResponse toResponse(RecognitionEntry entry) {
        List<DeviceReferenceResponse> ancestors = new ArrayList<>();
        for (int i = 0; i < entry.ancestorIds().size(); i++) {
            ancestors.add(DeviceReferenceResponse.create(entry.ancestorIds().get(i),
                    i < entry.ancestorNames().size() ? entry.ancestorNames().get(i) : null));
        }

        List<AssetRecognitionEvidenceResponse> evidence = new ArrayList<>();
        for (RecognitionEvidenceEntry e : entry.evidence()) {
            DateTime lastSeen = null;
            if (e.lastSeen() != null) {
                try {
                    lastSeen = DateTime.parse(e.lastSeen());
                } catch (IllegalArgumentException ignored) {
                }
            }

            evidence.add(AssetRecognitionEvidenceResponse.create(
                    e.indicator(),
                    e.observable(),
                    Observable.ofKey(e.observable()).map(Observable::title).orElse(e.observable()),
                    e.value(),
                    e.weight(),
                    lastSeen,
                    e.description()
            ));
        }

        return AssetRecognitionResponse.create(
                entry.uuid(),
                DeviceReferenceResponse.create(entry.definitionId(), entry.definitionName()),
                DeviceReferenceResponse.create(entry.categoryId(), entry.categoryName()),
                entry.vendor(),
                ancestors,
                entry.vampire(),
                entry.conflicting(),
                entry.score(),
                entry.threshold(),
                evidence,
                entry.firstRecognizedAt(),
                entry.lastConfirmedAt(),
                entry.endedAt(),
                entry.endReason()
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
