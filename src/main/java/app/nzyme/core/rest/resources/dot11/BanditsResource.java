package app.nzyme.core.rest.resources.dot11;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.dot11.bandits.BanditDefinition;
import app.nzyme.core.dot11.bandits.BanditDefinitions;
import app.nzyme.core.dot11.bandits.BanditExclusions;
import app.nzyme.core.dot11.bandits.BanditMatchType;
import app.nzyme.core.dot11.bandits.BanditObservable;
import app.nzyme.core.dot11.bandits.BanditRegistryKeys;
import app.nzyme.core.dot11.bandits.BanditRule;
import app.nzyme.core.dot11.bandits.BanditRules;
import app.nzyme.core.dot11.bandits.BanditSource;
import app.nzyme.core.dot11.bandits.Bandits;
import app.nzyme.core.registry.RegistryChangeValidator;
import app.nzyme.core.rest.UserAuthenticatedResource;
import app.nzyme.core.rest.requests.CreateCustomBanditRequest;
import app.nzyme.core.rest.requests.GenericConfigurationUpdateRequest;
import app.nzyme.core.rest.requests.UpdateCustomBanditRequest;
import app.nzyme.core.rest.responses.dot11.bandits.BanditDefinitionResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditMatchTypeResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditObservableResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditRuleOptionsResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditsConfigurationResponse;
import app.nzyme.core.rest.responses.dot11.bandits.BanditDefinitionsResponse;
import app.nzyme.core.rest.responses.dot11.bandits.CustomBanditCreatedResponse;
import app.nzyme.core.rest.responses.misc.ErrorResponse;
import app.nzyme.core.util.filters.FilterMatcher;
import app.nzyme.plugin.RegistryKey;
import app.nzyme.plugin.rest.configuration.ConfigurationEntryResponse;
import app.nzyme.plugin.rest.configuration.ConfigurationEntryValueType;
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
import jakarta.inject.Inject;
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

import org.joda.time.DateTime;

import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Path("/api/dot11/bandits")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(value = PermissionLevel.ANY, featurePermissions = { "dot11_monitoring_manage" })
@Tag(name = "Bandits", description = "A bandit is a WiFi attack platform like a WiFi Pineapple or a Pwnagotchi. A "
        + "bandit definition has rules, and a BSSID that a tap records is detected as the bandit when it matches "
        + "one of them. A rule has conditions on what was observed of the BSSID: its fingerprints at high, medium "
        + "or low resolution, the SSIDs it advertises, the BSSID itself, its hardware vendor, or a detection the "
        + "tap made. Definitions come from Nzyme Connect, according to the level of the cluster, and you can "
        + "define custom bandits per tenant. All endpoints require the dot11_monitoring_manage feature permission.",
        externalDocs = @ExternalDocumentation(description = "WiFi bandits in the Nzyme documentation",
                url = "https://go.nzyme.org/wifi-bandits"))
public class BanditsResource extends UserAuthenticatedResource {

    private static final int MAX_PAGE_SIZE = 250;

    @Inject
    private NzymeNode nzyme;

    @GET
    @Path("/definitions")
    @Operation(operationId = "findBanditDefinitions", summary = "List bandit definitions",
            description = "Returns the bandit definitions this node loaded from Nzyme Connect together with the "
                    + "custom bandits of a tenant, as one list. Of the WiFi device definitions of Nzyme Connect, "
                    + "only the ones that are marked as a bandit are bandit definitions. Each definition names its "
                    + "source, "
                    + "CONNECT or CUSTOM. The response also holds the version of the definitions from Nzyme "
                    + "Connect and when this node loaded them. Without Nzyme Connect, or when the cluster does not "
                    + "get bandit definitions, loaded is false and the list holds the custom bandits only. "
                    + "The list also holds the custom bandits only when the tenant does not detect bandits from "
                    + "Nzyme Connect. "
                    + "Definitions and rules from Nzyme Connect that this version of Nzyme cannot use are counted "
                    + "and left out. A tenant can have up to 500 custom bandits. Each definition says if it is "
                    + "enabled for the tenant. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Definitions found.",
            content = @Content(schema = @Schema(implementation = BanditDefinitionsResponse.class)))
    @ApiResponse(responseCode = "400", description = "Missing organization or tenant, invalid filters or sorting, page size above 250, or a negative page size or offset.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not accessible by the calling user.", content = @Content)
    public Response findAllDefinitions(@Parameter(hidden = true) @Context SecurityContext sc,
                                       @Parameter(description = "Organization UUID.") @QueryParam("organization_id") UUID organizationId,
                                       @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") UUID tenantId,
                                       @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder. Fields: name, source, description, category, rules, enabled.") @QueryParam("filters") @Nullable String filtersParameter,
                                       @Parameter(description = "Sorting column: NAME, CATEGORY, SOURCE, RULES or ENABLED. Omit to sort by NAME.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                       @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                       @Parameter(description = "Page size. Cannot exceed 250.") @QueryParam("limit") int limit,
                                       @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (organizationId == null || tenantId == null || limit > MAX_PAGE_SIZE || limit < 0 || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (!passedTenantDataAccessible(sc, organizationId, tenantId) || !tenantExists(organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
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

        Bandits bandits = nzyme.getDot11().bandits();
        Optional<BanditDefinitions> catalog = bandits.catalog();

        boolean connectDetected = bandits.configuration(organizationId, tenantId).connectEnabled();
        Map<String, Bandits.Disabled> disabled = bandits.findDisabled(organizationId, tenantId);

        List<BanditDefinitionResponse> rows = Lists.newArrayList();
        if (catalog.isPresent() && connectDetected) {
            for (BanditDefinition definition : catalog.get().bandits()) {
                Bandits.Disabled d = disabled.get(Bandits.disabledKey(definition.source(), definition.id()));
                rows.add(definitionResponse(definition, 0, null, null, levelVisible(sc), d == null, d));
            }
        }

        int connectDefinitions = rows.size();
        for (Bandits.CustomBandit bandit : bandits.findAllCustom(organizationId, tenantId,
                Bandits.MAX_CUSTOM_BANDITS, 0)) {
            rows.add(customResponse(bandit,
                    disabled.get(Bandits.disabledKey(BanditSource.CUSTOM, bandit.uuid().toString()))));
        }

        List<BanditDefinitionResponse> matching = Lists.newArrayList();
        try {
            FilterMatcher filters = FilterMatcher.of(parseFilters(filtersParameter, sc), DEFINITION_FILTER_FIELDS);
            filters.prepare(nzyme.getDatabase(), field -> rows.stream()
                    .map(row -> definitionFilterValue(row, field) instanceof String text ? text : null)
                    .toList());

            for (BanditDefinitionResponse row : rows) {
                if (filters.matches(field -> definitionFilterValue(row, field))) {
                    matching.add(row);
                }
            }
        } catch (IllegalArgumentException e) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Comparator<BanditDefinitionResponse> byName = Comparator
                .comparing((BanditDefinitionResponse d) -> d.name().toLowerCase())
                .thenComparing(BanditDefinitionResponse::source)
                .thenComparing(BanditDefinitionResponse::id);
        Comparator<BanditDefinitionResponse> by = switch (order) {
            case NAME -> byName;
            case CATEGORY -> Comparator.comparing((BanditDefinitionResponse d) ->
                    d.category() == null ? "" : d.category().toLowerCase());
            case SOURCE -> Comparator.comparing(BanditDefinitionResponse::sourceTitle);
            case RULES -> Comparator.comparingInt((BanditDefinitionResponse d) -> d.rules().size());
            case ENABLED -> Comparator.comparing((BanditDefinitionResponse d) -> Boolean.TRUE.equals(d.enabled()));
        };
        matching.sort((direction == OrderDirection.DESC ? by.reversed() : by).thenComparing(byName));

        List<BanditDefinitionResponse> page = matching.stream().skip(offset).limit(limit).toList();

        return Response.ok(BanditDefinitionsResponse.create(
                nzyme.getConnect().isEnabled(),
                connectDetected,
                catalog.isPresent(),
                levelVisible(sc) ? catalog.map(BanditDefinitions::level).orElse(null) : null,
                catalog.map(BanditDefinitions::versionHash).orElse(null),
                catalog.isPresent() ? bandits.loadedAt().orElse(null) : null,
                connectDefinitions,
                rows.size() - connectDefinitions,
                catalog.map(BanditDefinitions::skippedDefinitions).orElse(0),
                catalog.map(BanditDefinitions::skippedRules).orElse(0),
                matching.size(),
                page
        )).build();
    }

    @GET
    @Path("/connect/show/{id}")
    @Operation(operationId = "findConnectBandit", summary = "Get a bandit from Nzyme Connect",
            description = "With an organization and a tenant, the response says if the bandit is enabled for "
                    + "that tenant.")
    @ApiResponse(responseCode = "200", description = "Bandit found.",
            content = @Content(schema = @Schema(implementation = BanditDefinitionResponse.class)))
    @ApiResponse(responseCode = "400", description = "Only one of organization and tenant was passed.", content = @Content)
    @ApiResponse(responseCode = "404", description = "No bandit with this id in the loaded definitions, or the organization or tenant is not accessible by the calling user.", content = @Content)
    public Response findOneConnect(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Id of the bandit.") @PathParam("id") String id,
                                   @Parameter(description = "Organization UUID. Optional.") @QueryParam("organization_id") @Nullable UUID organizationId,
                                   @Parameter(description = "Tenant UUID. Optional.") @QueryParam("tenant_id") @Nullable UUID tenantId) {
        if ((organizationId == null) != (tenantId == null)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (organizationId != null && (!passedTenantDataAccessible(sc, organizationId, tenantId)
                || !tenantExists(organizationId, tenantId))) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<BanditDefinition> definition = nzyme.getDot11().bandits().catalog().flatMap(c -> c.bandit(id));
        if (definition.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (organizationId == null) {
            return Response.ok(definitionResponse(definition.get(), 0, null, null, levelVisible(sc), null, null))
                    .build();
        }

        Bandits.Disabled disabled = nzyme.getDot11().bandits()
                .findDisabled(BanditSource.CONNECT, definition.get().id(), organizationId, tenantId).orElse(null);

        return Response.ok(definitionResponse(definition.get(), 0, null, null, levelVisible(sc), disabled == null,
                disabled)).build();
    }

    @GET
    @Path("/rules/options")
    @Operation(operationId = "findBanditRuleOptions", summary = "Get what a bandit rule can be made of",
            description = "Returns the observables a condition can be about, with the match types each of them "
                    + "allows and its values if they are fixed, and the limits of a custom bandit.")
    @ApiResponse(responseCode = "200", description = "Options found.",
            content = @Content(schema = @Schema(implementation = BanditRuleOptionsResponse.class)))
    public Response ruleOptions() {
        List<BanditObservableResponse> observables = Arrays.stream(BanditObservable.values())
                .map(o -> BanditObservableResponse.create(
                        o.key(),
                        o.title(),
                        o.matchTypes().stream().map(m -> BanditMatchTypeResponse.create(m.key(), m.title())).toList(),
                        o.fixedValues() == null ? Collections.emptyList() : o.fixedValues()
                ))
                .toList();

        return Response.ok(BanditRuleOptionsResponse.create(
                observables,
                BanditRules.MAX_RULES,
                BanditRules.MAX_CONDITIONS,
                BanditRules.MAX_VALUES,
                BanditRules.MAX_STRING_LENGTH,
                BanditRules.MAX_DESCRIPTION_LENGTH,
                Bandits.MAX_CUSTOM_BANDITS
        )).build();
    }

    @GET
    @Path("/custom/show/{id}")
    @Operation(operationId = "findCustomBandit", summary = "Get a custom bandit")
    @ApiResponse(responseCode = "200", description = "Bandit found.",
            content = @Content(schema = @Schema(implementation = BanditDefinitionResponse.class)))
    @ApiResponse(responseCode = "404", description = "Bandit not found or not accessible by the calling user.", content = @Content)
    public Response findOneCustom(@Parameter(hidden = true) @Context SecurityContext sc,
                                  @Parameter(description = "Custom bandit UUID.") @PathParam("id") UUID id) {
        Optional<Bandits.CustomBandit> bandit = accessibleCustom(sc, id);
        if (bandit.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(customResponse(bandit.get(), nzyme.getDot11().bandits().findDisabled(
                BanditSource.CUSTOM, bandit.get().uuid().toString(), bandit.get().organizationId(),
                bandit.get().tenantId()).orElse(null))).build();
    }

    @POST
    @Path("/custom")
    @Operation(operationId = "createCustomBandit", summary = "Create a custom bandit",
            description = "Creates a custom bandit of a tenant. It is applied to reports of the taps of the tenant "
                    + "within 30 seconds. A value of a fingerprint condition has 64 hexadecimal characters. "
                    + "Values of BSSID conditions are whole bytes for the match types equals, prefix and suffix. "
                    + "Globs know * and ?. Regular expressions are searched for in the observed value, without "
                    + "regard to case, and cannot use backreferences, lookarounds, named or atomic groups, "
                    + "possessive quantifiers or nested character classes. A part of an expression that can match "
                    + "nothing cannot be repeated and cannot be an alternative. An expression that takes too many "
                    + "steps on a value counts as not matching it. A rule needs one condition that is not negated. "
                    + "A bandit has up to 128 rules of up to 8 conditions of up to 256 values, up to 8,192 values in "
                    + "all, and up to 512 values in conditions with a match type other than equals. All custom "
                    + "bandits of a tenant together have up to 50,000 values, and up to 2,000 in conditions with a "
                    + "match type other than equals.")
    @ApiResponse(responseCode = "201", description = "Bandit created.",
            content = @Content(schema = @Schema(implementation = CustomBanditCreatedResponse.class)))
    @ApiResponse(responseCode = "400", description = "Missing or unreadable request body.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid name, description or rules, or the tenant has 500 custom bandits. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response createCustom(@Parameter(hidden = true) @Context SecurityContext sc,
                                 @RequestBody(description = "The bandit.", required = true, content = @Content(mediaType = "application/json"))
                                 CreateCustomBanditRequest req) {
        if (req == null || req.organizationId() == null || req.tenantId() == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        if (!passedTenantDataAccessible(sc, req.organizationId(), req.tenantId())) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (!tenantExists(req.organizationId(), req.tenantId())) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        String name;
        String description;
        List<BanditRule> rules;
        try {
            name = validateName(req.name());
            description = validateDescription(req.description());
            rules = validateRules(req.rules());
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        Optional<String> sizeError = nzyme.getDot11().bandits()
                .customSizeError(req.organizationId(), req.tenantId(), null, rules);
        if (sizeError.isPresent()) {
            return unprocessable(sizeError.get());
        }

        Optional<UUID> uuid = nzyme.getDot11().bandits()
                .createCustom(req.organizationId(), req.tenantId(), name, description, rules);
        if (uuid.isEmpty()) {
            return unprocessable("There cannot be more than " + Bandits.MAX_CUSTOM_BANDITS + " custom bandits.");
        }

        return Response.status(Response.Status.CREATED).entity(CustomBanditCreatedResponse.create(uuid.get())).build();
    }

    @PUT
    @Path("/custom/show/{id}")
    @Operation(operationId = "updateCustomBandit", summary = "Update a custom bandit",
            description = "Replaces name, description and all rules of a custom bandit. Recorded detections stay "
                    + "as they are. The rules follow what is described for creating a custom bandit.")
    @ApiResponse(responseCode = "200", description = "Bandit updated.", content = @Content)
    @ApiResponse(responseCode = "400", description = "Missing or unreadable request body.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Bandit not found or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "Invalid name, description or rules. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response updateCustom(@Parameter(hidden = true) @Context SecurityContext sc,
                                 @Parameter(description = "Custom bandit UUID.") @PathParam("id") UUID id,
                                 @RequestBody(description = "The new bandit data.", required = true, content = @Content(mediaType = "application/json"))
                                 UpdateCustomBanditRequest req) {
        if (req == null) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Optional<Bandits.CustomBandit> bandit = accessibleCustom(sc, id);
        if (bandit.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        String name;
        String description;
        List<BanditRule> rules;
        try {
            name = validateName(req.name());
            description = validateDescription(req.description());
            rules = validateRules(req.rules());
        } catch (IllegalArgumentException e) {
            return unprocessable(e.getMessage());
        }

        Optional<String> sizeError = nzyme.getDot11().bandits().customSizeError(
                bandit.get().organizationId(), bandit.get().tenantId(), bandit.get(), rules);
        if (sizeError.isPresent()) {
            return unprocessable(sizeError.get());
        }

        nzyme.getDot11().bandits().updateCustom(bandit.get(), name, description, rules);

        return Response.ok().build();
    }

    @PUT
    @Path("/organization/{organization_id}/tenant/{tenant_id}/definitions/{source}/{id}/enabled/{enabled}")
    @Operation(operationId = "setBanditEnabled", summary = "Enable or disable a bandit",
            description = "Disables or enables a bandit from Nzyme Connect or a custom bandit for a tenant. A "
                    + "disabled bandit records no new detections and raises no alerts. Its recorded detections "
                    + "stay. The change applies to reports of taps within 30 seconds. A bandit from Nzyme "
                    + "Connect stays disabled when its definition changes. A tenant can have up to 10,000 "
                    + "disabled bandits.")
    @ApiResponse(responseCode = "200", description = "Bandit enabled or disabled.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The source is neither CONNECT nor CUSTOM, or the enabled state is neither true nor false.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found or not accessible by the calling user, no bandit of this source and id to disable, or no custom bandit of this id to enable.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The tenant has 10,000 disabled bandits. The response body contains the reason.",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public Response setEnabled(@Parameter(hidden = true) @Context SecurityContext sc,
                               @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                               @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                               @Parameter(description = "Source of the bandit, CONNECT or CUSTOM.") @PathParam("source") String sourceParam,
                               @Parameter(description = "Id of the bandit from Nzyme Connect, or UUID of the custom bandit.") @PathParam("id") String id,
                               @Parameter(description = "true or false.") @PathParam("enabled") String enabledParam) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId) || !tenantExists(organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Optional<BanditSource> source = BanditSource.ofName(sourceParam);
        if (source.isEmpty() || (!"true".equals(enabledParam) && !"false".equals(enabledParam))) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Bandits bandits = nzyme.getDot11().bandits();
        Optional<BanditDefinition> definition = bandits.findDefinition(source.get(), id, organizationId, tenantId);

        if (Boolean.parseBoolean(enabledParam)) {
            // A bandit that left the definitions from Nzyme Connect while it was disabled can still be enabled.
            if (definition.isEmpty() && source.get() == BanditSource.CUSTOM) {
                return Response.status(Response.Status.NOT_FOUND).build();
            }

            bandits.enable(source.get(), definition.map(BanditDefinition::id).orElse(id), organizationId, tenantId);
            return Response.ok().build();
        }

        if (definition.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        // The id is stored as the definition has it, never as it was passed.
        boolean disabled = bandits.disable(source.get(), definition.get().id(), organizationId, tenantId,
                getAuthenticatedUser(sc).getUserId(), getAuthenticatedUser(sc).getName(),
                getAuthenticatedUser(sc).getEmail());
        if (!disabled) {
            return unprocessable("There cannot be more than " + Bandits.MAX_DISABLED_BANDITS
                    + " disabled bandits.");
        }

        return Response.ok().build();
    }

    @DELETE
    @Path("/custom/show/{id}")
    @Operation(operationId = "deleteCustomBandit", summary = "Delete a custom bandit",
            description = "Deletes a custom bandit. Its recorded detections stay until they are deleted or reach "
                    + "the end of the WiFi data retention time. Exclusions for the bandit stay and no longer "
                    + "apply to anything.")
    @ApiResponse(responseCode = "200", description = "Bandit deleted.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Bandit not found or not accessible by the calling user.", content = @Content)
    public Response deleteCustom(@Parameter(hidden = true) @Context SecurityContext sc,
                                 @Parameter(description = "Custom bandit UUID.") @PathParam("id") UUID id) {
        Optional<Bandits.CustomBandit> bandit = accessibleCustom(sc, id);
        if (bandit.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        nzyme.getDot11().bandits().deleteCustom(bandit.get());

        return Response.ok().build();
    }

    @GET
    @Path("/organization/{organization_id}/tenant/{tenant_id}/configuration")
    @Operation(operationId = "findBanditsConfiguration", summary = "Get the bandit configuration of a tenant",
            description = "Returns the settings of the tenant in two groups: whether bandits are detected, and "
                    + "which detected bandits raise alerts.")
    @ApiResponse(responseCode = "200", description = "Configuration found.",
            content = @Content(schema = @Schema(implementation = BanditsConfigurationResponse.class)))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response configuration(@Parameter(hidden = true) @Context SecurityContext sc,
                                  @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                  @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId) || !tenantExists(organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        Bandits.Configuration configuration = nzyme.getDot11().bandits().configuration(organizationId, tenantId);

        return Response.ok(BanditsConfigurationResponse.create(
                List.of(
                        entry(BanditRegistryKeys.DETECTION_ENABLED, "Bandit detection enabled",
                                configuration.detectionEnabled()),
                        entry(BanditRegistryKeys.CONNECT_ENABLED, "Detect bandits from Nzyme Connect",
                                configuration.connectEnabled())
                ),
                List.of(
                        entry(BanditRegistryKeys.ALERT_ON_CONNECT, "Alert on bandits from Nzyme Connect",
                                configuration.alertOnConnect()),
                        entry(BanditRegistryKeys.ALERT_ON_CUSTOM, "Alert on custom bandits",
                                configuration.alertOnCustom())
                )
        )).build();
    }

    @PUT
    @Path("/organization/{organization_id}/tenant/{tenant_id}/configuration")
    @Operation(operationId = "updateBanditsConfiguration", summary = "Update the bandit configuration of a tenant",
            description = "Updates one or more settings of the tenant. Accepted keys are the keys returned by the "
                    + "configuration endpoint. A change applies to reports of taps within 30 seconds and does not "
                    + "touch recorded detections.")
    @ApiResponse(responseCode = "200", description = "Configuration updated.", content = @Content)
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The change is empty, contains a key that is not part of the bandit configuration, or a value violates the constraints of its configuration key.", content = @Content)
    public Response updateConfiguration(@Parameter(hidden = true) @Context SecurityContext sc,
                                        @Parameter(description = "Organization UUID.") @PathParam("organization_id") UUID organizationId,
                                        @Parameter(description = "Tenant UUID.") @PathParam("tenant_id") UUID tenantId,
                                        @RequestBody(description = "Map of configuration keys and their new values, wrapped in a change field.", required = true, content = @Content(mediaType = "application/json"))
                                        GenericConfigurationUpdateRequest req) {
        if (!passedTenantDataAccessible(sc, organizationId, tenantId) || !tenantExists(organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        if (req == null || req.change() == null || req.change().isEmpty()) {
            return Response.status(422).build();
        }

        Optional<List<RegistryChangeValidator.Change>> changes = RegistryChangeValidator
                .allowing(BanditRegistryKeys.ALL)
                .validate(req.change());

        if (changes.isEmpty()) {
            return Response.status(422).build();
        }

        for (RegistryChangeValidator.Change c : changes.get()) {
            nzyme.getDatabaseCoreRegistry().setValue(c.key(), c.value(), organizationId, tenantId);
        }

        nzyme.getDot11().bandits().changed(organizationId, tenantId);

        return Response.ok().build();
    }

    private enum DefinitionOrder {
        NAME, CATEGORY, SOURCE, RULES, ENABLED
    }

    private static final Map<String, FilterMatcher.Type> DEFINITION_FILTER_FIELDS = Map.of(
            "name", FilterMatcher.Type.STRING,
            "source", FilterMatcher.Type.STRING,
            "description", FilterMatcher.Type.STRING,
            "category", FilterMatcher.Type.STRING,
            "rules", FilterMatcher.Type.NUMBER,
            "enabled", FilterMatcher.Type.BOOLEAN
    );

    @Nullable
    private static Object definitionFilterValue(BanditDefinitionResponse row, String field) {
        return switch (field) {
            case "name" -> row.name();
            case "source" -> row.source();
            case "description" -> row.description();
            case "category" -> row.category();
            case "rules" -> row.rules().size();
            case "enabled" -> Boolean.TRUE.equals(row.enabled());
            default -> null;
        };
    }

    private boolean levelVisible(SecurityContext sc) {
        return getAuthenticatedUser(sc).isSuperAdministrator();
    }

    // A super administrator passes the access check for a tenant that does not exist or is not of the organization.
    private boolean tenantExists(UUID organizationId, UUID tenantId) {
        return nzyme.getAuthenticationService().findTenant(tenantId)
                .filter(tenant -> tenant.organizationUuid().equals(organizationId)).isPresent();
    }

    private Optional<Bandits.CustomBandit> accessibleCustom(SecurityContext sc, UUID id) {
        return nzyme.getDot11().bandits().findCustom(id)
                .filter(bandit -> passedTenantDataAccessible(sc, bandit.organizationId(), bandit.tenantId()));
    }

    private static BanditDefinitionResponse customResponse(Bandits.CustomBandit bandit,
                                                           @Nullable Bandits.Disabled disabled) {
        return definitionResponse(bandit.definition(), bandit.unusableRules(), bandit.createdAt(), bandit.updatedAt(),
                false, disabled == null, disabled);
    }

    static BanditDefinitionResponse definitionResponse(BanditDefinition definition,
                                                       int unusableRules,
                                                       @Nullable DateTime createdAt,
                                                       @Nullable DateTime updatedAt,
                                                       boolean levelVisible,
                                                       @Nullable Boolean enabled,
                                                       @Nullable Bandits.Disabled disabled) {
        return BanditDefinitionResponse.create(
                definition.source().name(),
                definition.source().title(),
                definition.id(),
                definition.name(),
                definition.description(),
                definition.category(),
                levelVisible ? definition.level() : null,
                definition.rules(),
                unusableRules,
                enabled,
                disabled == null ? null : disabled.at(),
                disabled == null ? null : disabled.byName(),
                createdAt,
                updatedAt
        );
    }

    private static ConfigurationEntryResponse entry(RegistryKey key, String title, boolean value) {
        return ConfigurationEntryResponse.create(
                key.key(),
                title,
                value,
                ConfigurationEntryValueType.BOOLEAN,
                key.defaultValue().orElse(null),
                key.constraints().orElse(Collections.emptyList()),
                "wifi-bandits"
        );
    }

    private static String validateName(@Nullable String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("The name cannot be empty.");
        }

        if (trimmed.length() > Bandits.MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("The name cannot be longer than " + Bandits.MAX_NAME_LENGTH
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

    private static List<BanditRule> validateRules(@Nullable List<BanditRule> rules) {
        List<BanditRule> normalized = BanditRules.normalize(rules);
        Optional<String> error = BanditRules.validate(normalized);
        if (error.isPresent()) {
            throw new IllegalArgumentException(error.get());
        }

        return normalized;
    }

    private static Response unprocessable(String message) {
        return Response.status(422).entity(ErrorResponse.create(message)).build();
    }

}
