package app.nzyme.core.rest.resources.dot11;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.context.db.MacAddressContextEntry;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.TooMuchDataException;
import app.nzyme.core.dot11.bandits.BanditDefinition;
import app.nzyme.core.dot11.bandits.BanditDefinitions;
import app.nzyme.core.dot11.bandits.BanditRule;
import app.nzyme.core.dot11.bandits.Bandits;
import app.nzyme.core.dot11.bandits.DeviceRecognitions;
import app.nzyme.core.rest.TapDataHandlingResource;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.responses.dot11.Dot11MacAddressContextResponse;
import app.nzyme.core.rest.responses.dot11.Dot11MacAddressResponse;
import app.nzyme.core.rest.responses.dot11.devices.Dot11DeviceBssidResponse;
import app.nzyme.core.rest.responses.dot11.devices.Dot11DeviceBssidsResponse;
import app.nzyme.core.rest.responses.dot11.devices.Dot11DeviceDefinitionResponse;
import app.nzyme.core.rest.responses.dot11.devices.Dot11DeviceDefinitionsResponse;
import app.nzyme.core.rest.responses.dot11.devices.Dot11RecognizedDeviceResponse;
import app.nzyme.core.rest.responses.dot11.devices.Dot11RecognizedDeviceSummaryResponse;
import app.nzyme.core.rest.responses.dot11.devices.Dot11RecognizedDevicesResponse;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.Tools;
import app.nzyme.core.util.filters.FilterMatcher;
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
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Path("/api/dot11/devices")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "WiFi Device Definitions", description = "A WiFi device definition says what the device behind a "
        + "BSSID likely is, like a mobile hotspot of a phone or a WiFi attack platform. Definitions come from "
        + "Nzyme Connect, according to the level of the cluster, and are organized in categories. A definition "
        + "has rules, and a BSSID that a tap records is recognized as the device when it matches one of them. A "
        + "rule has conditions on what was observed of the BSSID: its fingerprints at high, medium or low "
        + "resolution, the SSIDs it advertises, the BSSID itself, its hardware vendor, or a detection the tap "
        + "made. The rules are not returned here. Reports of taps are compared with the definitions as they arrive. A recognition is recorded "
        + "per tap, BSSID and definition, with the time it was first and last seen, and is retention cleaned "
        + "with the other WiFi data. A report records at most 2,000 recognitions. Recognitions of a definition "
        + "that Nzyme Connect no longer provides are not returned. A definition that is marked as a bandit is "
        + "also a bandit definition, and a BSSID that matches it is also a detected bandit if the tenant detects "
        + "bandits.",
        externalDocs = @ExternalDocumentation(description = "WiFi device definitions in the Nzyme documentation",
                url = "https://go.nzyme.org/wifi-device-definitions"))
public class Dot11DeviceDefinitionsResource extends TapDataHandlingResource {

    private static final int MAX_PAGE_SIZE = 250;

    private static final String TAPS_DESCRIPTION = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.";
    private static final String TIME_RANGE_DESCRIPTION = "Time range selector. Accepts the same format as the web interface time range picker.";

    private enum DefinitionOrder {
        NAME, CATEGORY, BANDIT, RULES
    }

    private static final Map<String, FilterMatcher.Type> DEFINITION_FILTER_FIELDS = Map.of(
            "name", FilterMatcher.Type.STRING,
            "description", FilterMatcher.Type.STRING,
            "category", FilterMatcher.Type.STRING,
            "bandit", FilterMatcher.Type.BOOLEAN,
            "rules", FilterMatcher.Type.NUMBER
    );

    @Inject
    private NzymeNode nzyme;

    @GET
    @Path("/definitions")
    @Operation(operationId = "findDot11DeviceDefinitions", summary = "List WiFi device definitions",
            description = "Returns the WiFi device definitions this node loaded from Nzyme Connect, with their "
                    + "version and when this node loaded them. Without Nzyme Connect, or when the cluster does not "
                    + "get WiFi device definitions, loaded is false and the list is empty. Definitions and rules "
                    + "that this version of Nzyme cannot use are counted and left out. Sorts by name unless you "
                    + "pass a sorting column and direction. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "Definitions found.",
            content = @Content(schema = @Schema(implementation = Dot11DeviceDefinitionsResponse.class)))
    @ApiResponse(responseCode = "400", description = "Invalid filters or sorting, page size above 250, or a negative page size or offset.", content = @Content)
    public Response findAllDefinitions(@Parameter(hidden = true) @Context SecurityContext sc,
                                       @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder. Fields: name, description, category, bandit, rules.") @QueryParam("filters") String filtersParameter,
                                       @Parameter(description = "Sorting column: NAME, CATEGORY, BANDIT or RULES. Omit to sort by NAME.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                       @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                       @Parameter(description = "Page size. Cannot exceed 250.") @QueryParam("limit") int limit,
                                       @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        if (limit > MAX_PAGE_SIZE || limit < 0 || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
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
        boolean levelVisible = getAuthenticatedUser(sc).isSuperAdministrator();

        List<BanditDefinition> definitions = catalog
                .map(c -> List.copyOf(c.definitions())).orElse(List.of());

        List<BanditDefinition> matching = Lists.newArrayList();
        try {
            FilterMatcher filters = FilterMatcher.of(parseFilters(filtersParameter, sc), DEFINITION_FILTER_FIELDS);
            filters.prepare(nzyme.getDatabase(), field -> definitions.stream()
                    .map(definition -> filterValue(definition, field) instanceof String text ? text : null)
                    .toList());

            for (BanditDefinition definition : definitions) {
                if (filters.matches(field -> filterValue(definition, field))) {
                    matching.add(definition);
                }
            }
        } catch (IllegalArgumentException e) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Comparator<BanditDefinition> byName = Comparator
                .comparing((BanditDefinition d) -> d.name().toLowerCase())
                .thenComparing(BanditDefinition::id);
        Comparator<BanditDefinition> by = switch (order) {
            case NAME -> byName;
            case CATEGORY -> Comparator.comparing((BanditDefinition d) ->
                    d.category() == null ? "" : d.category().toLowerCase());
            case BANDIT -> Comparator.comparing(BanditDefinition::bandit);
            case RULES -> Comparator.comparingInt((BanditDefinition d) -> d.rules().size());
        };
        matching.sort((direction == OrderDirection.DESC ? by.reversed() : by).thenComparing(byName));

        return Response.ok(Dot11DeviceDefinitionsResponse.create(
                nzyme.getConnect().isEnabled(),
                catalog.isPresent(),
                levelVisible ? catalog.map(BanditDefinitions::level).orElse(null) : null,
                catalog.map(BanditDefinitions::versionHash).orElse(null),
                catalog.isPresent() ? bandits.loadedAt().orElse(null) : null,
                definitions.size(),
                catalog.map(c -> c.bandits().size()).orElse(0),
                catalog.map(BanditDefinitions::categoryCount).orElse(0),
                catalog.map(BanditDefinitions::skippedDefinitions).orElse(0),
                catalog.map(BanditDefinitions::skippedRules).orElse(0),
                matching.size(),
                matching.stream().skip(offset).limit(limit)
                        .map(definition -> definitionResponse(definition, levelVisible)).toList()
        )).build();
    }

    @GET
    @Path("/definitions/show/{id}")
    @Operation(operationId = "findDot11DeviceDefinition", summary = "Get a WiFi device definition")
    @ApiResponse(responseCode = "200", description = "Definition found.",
            content = @Content(schema = @Schema(implementation = Dot11DeviceDefinitionResponse.class)))
    @ApiResponse(responseCode = "404", description = "No definition with this id in the loaded definitions.", content = @Content)
    public Response findDefinition(@Parameter(hidden = true) @Context SecurityContext sc,
                                   @Parameter(description = "Id of the definition.") @PathParam("id") String id) {
        Optional<BanditDefinition> definition = nzyme.getDot11().bandits().catalog().flatMap(c -> c.definition(id));
        if (definition.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        return Response.ok(definitionResponse(definition.get(), getAuthenticatedUser(sc).isSuperAdministrator()))
                .build();
    }

    @GET
    @Path("/definitions/show/{id}/bssids")
    @Operation(operationId = "findDot11DeviceDefinitionBssids", summary = "List the BSSIDs recognized as a WiFi device",
            description = "Returns the BSSIDs that the selected taps recognized as the device at any point inside "
                    + "the time range. Sorts by the time a BSSID was last recognized, descending, unless you pass "
                    + "a sorting column and direction. Results are paginated.")
    @ApiResponse(responseCode = "200", description = "BSSIDs found.",
            content = @Content(schema = @Schema(implementation = Dot11DeviceBssidsResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown sorting column or direction, page size above 250, or a negative page size or offset.", content = @Content)
    @ApiResponse(responseCode = "404", description = "No definition with this id in the loaded definitions.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The selected taps hold more recognitions of the device than can be read in time.", content = @Content)
    public Response findBssidsOfDefinition(@Parameter(hidden = true) @Context SecurityContext sc,
                                           @Parameter(description = "Id of the definition.") @PathParam("id") String id,
                                           @Parameter(description = TIME_RANGE_DESCRIPTION) @QueryParam("time_range") @Valid String timeRangeParameter,
                                           @Parameter(description = TAPS_DESCRIPTION) @QueryParam("taps") String taps,
                                           @Parameter(description = "Sorting column: BSSID, TAP_COUNT, FIRST_SEEN or LAST_SEEN. Omit to sort by LAST_SEEN.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                           @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                           @Parameter(description = "Page size. Cannot exceed 250.") @QueryParam("limit") int limit,
                                           @Parameter(description = "Page offset.") @QueryParam("offset") int offset) {
        AuthenticatedUser user = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(user, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        if (limit > MAX_PAGE_SIZE || limit < 0 || offset < 0) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        DeviceRecognitions.OrderColumn orderColumn = DeviceRecognitions.OrderColumn.LAST_SEEN;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = DeviceRecognitions.OrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        Optional<BanditDefinition> definition = nzyme.getDot11().bandits().catalog().flatMap(c -> c.definition(id));
        if (definition.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        DeviceRecognitions recognitions = nzyme.getDot11().bandits().recognitions();

        long total;
        List<DeviceRecognitions.OfDefinition> page;
        try {
            total = recognitions.countOfDefinition(definition.get().id(), timeRange, tapUuids);
            page = recognitions.findOfDefinition(definition.get().id(), timeRange, tapUuids, orderColumn,
                    orderDirection, limit, offset);
        } catch (TooMuchDataException e) {
            return Response.status(422).build();
        }

        List<Dot11DeviceBssidResponse> bssids = Lists.newArrayList();
        for (DeviceRecognitions.OfDefinition recognition : page) {
            Optional<MacAddressContextEntry> context = nzyme.getContextService().findMacAddressContext(
                    recognition.bssid(), user.getOrganizationId(), user.getTenantId());

            bssids.add(Dot11DeviceBssidResponse.create(
                    Dot11MacAddressResponse.create(
                            recognition.bssid(),
                            nzyme.getOuiService().lookup(recognition.bssid()).orElse(null),
                            null,
                            context.map(c -> Dot11MacAddressContextResponse.create(
                                    c.name(), c.description(), c.notes())).orElse(null)
                    ),
                    recognition.tapCount(),
                    recognition.firstSeen(),
                    recognition.lastSeen()
            ));
        }

        return Response.ok(Dot11DeviceBssidsResponse.create(total, bssids)).build();
    }

    @GET
    @Path("/bssids/show/{bssid}")
    @Operation(operationId = "findDot11DevicesOfBssid", summary = "List the WiFi devices a BSSID was recognized as",
            description = "Returns the definitions that the selected taps saw the BSSID match at any point inside "
                    + "the time range, sorted by name, with the rule and what it matched on. Up to 100 definitions "
                    + "are returned, and limited says if there are more.")
    @ApiResponse(responseCode = "200", description = "Recognized devices found. The list is empty if there are none.",
            content = @Content(schema = @Schema(implementation = Dot11RecognizedDevicesResponse.class)))
    @ApiResponse(responseCode = "400", description = "Not a MAC address.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The recognitions could not be read in time.", content = @Content)
    public Response findDevicesOfBssid(@Parameter(hidden = true) @Context SecurityContext sc,
                                       @Parameter(description = "BSSID MAC address.") @PathParam("bssid") String bssid,
                                       @Parameter(description = TIME_RANGE_DESCRIPTION) @QueryParam("time_range") @Valid String timeRangeParameter,
                                       @Parameter(description = TAPS_DESCRIPTION) @QueryParam("taps") String taps) {
        List<UUID> tapUuids = parseAndValidateTapIds(getAuthenticatedUser(sc), nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        if (!Tools.isValidMacAddress(bssid)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Optional<BanditDefinitions> catalog = nzyme.getDot11().bandits().catalog();
        if (catalog.isEmpty()) {
            return Response.ok(Dot11RecognizedDevicesResponse.create(
                    false, List.of(), DeviceRecognitions.MAX_DEVICES_OF_BSSID, false)).build();
        }

        List<DeviceRecognitions.OfBssid> recognitions;
        try {
            recognitions = nzyme.getDot11().bandits().recognitions()
                    .findOfBssid(bssid.toUpperCase(), timeRange, tapUuids);
        } catch (TooMuchDataException e) {
            return Response.status(422).build();
        }

        boolean limited = recognitions.size() > DeviceRecognitions.MAX_DEVICES_OF_BSSID;

        List<Dot11RecognizedDeviceResponse> devices = Lists.newArrayList();
        for (DeviceRecognitions.OfBssid recognition : recognitions.stream()
                .limit(DeviceRecognitions.MAX_DEVICES_OF_BSSID).toList()) {
            Optional<BanditDefinition> definition = catalog.get().definition(recognition.definitionId());
            if (definition.isEmpty()) {
                continue;
            }

            devices.add(Dot11RecognizedDeviceResponse.create(
                    summaryResponse(definition.get()),
                    recognition.ruleId(),
                    definition.get().rules().stream()
                            .filter(rule -> rule.id().equals(recognition.ruleId()))
                            .map(BanditRule::description)
                            .filter(description -> description != null && !description.isBlank())
                            .findFirst()
                            .orElse(null),
                    recognition.evidence().stream().map(BanditDetectionsResource::evidence).toList(),
                    recognition.tapCount(),
                    recognition.firstSeen(),
                    recognition.lastSeen()
            ));
        }

        devices.sort(Comparator.comparing((Dot11RecognizedDeviceResponse d) -> d.definition().name().toLowerCase())
                .thenComparing(d -> d.definition().id()));

        return Response.ok(Dot11RecognizedDevicesResponse.create(
                true, devices, DeviceRecognitions.MAX_DEVICES_OF_BSSID, limited)).build();
    }

    static Dot11RecognizedDeviceSummaryResponse summaryResponse(BanditDefinition definition) {
        return Dot11RecognizedDeviceSummaryResponse.create(
                definition.id(), definition.name(), definition.category(), definition.bandit());
    }

    public static List<Dot11RecognizedDeviceSummaryResponse> summaryResponses(BanditDefinitions catalog,
                                                                              Collection<String> definitionIds) {
        return definitionIds.stream()
                .flatMap(id -> catalog.definition(id).stream())
                .sorted(Comparator.comparing((BanditDefinition d) -> d.name().toLowerCase())
                        .thenComparing(BanditDefinition::id))
                .map(Dot11DeviceDefinitionsResource::summaryResponse)
                .toList();
    }

    private static Dot11DeviceDefinitionResponse definitionResponse(BanditDefinition definition, boolean levelVisible) {
        return Dot11DeviceDefinitionResponse.create(
                definition.id(),
                definition.name(),
                definition.description(),
                definition.category(),
                definition.bandit(),
                levelVisible ? definition.level() : null,
                definition.rules().size()
        );
    }

    @Nullable
    private static Object filterValue(BanditDefinition definition, String field) {
        return switch (field) {
            case "name" -> definition.name();
            case "description" -> definition.description();
            case "category" -> definition.category();
            case "bandit" -> definition.bandit();
            case "rules" -> definition.rules().size();
            default -> null;
        };
    }

}
