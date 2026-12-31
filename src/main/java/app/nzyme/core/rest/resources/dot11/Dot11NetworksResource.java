package app.nzyme.core.rest.resources.dot11;

import app.nzyme.core.database.TooMuchDataException;
import app.nzyme.core.dot11.fingerprints.FingerprintParameter;
import app.nzyme.core.dot11.fingerprints.FingerprintParameterDecoder;
import app.nzyme.core.dot11.fingerprints.FingerprintParameters;
import app.nzyme.core.dot11.fingerprints.FingerprintResolution;
import app.nzyme.core.dot11.fingerprints.Fingerprints;
import app.nzyme.core.dot11.monitoring.CountryCodes;
import app.nzyme.core.rest.responses.dot11.fingerprints.*;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.context.db.MacAddressContextEntry;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.generic.ThreeColumnWithKeyHistogramOrderColumn;
import app.nzyme.core.dot11.AccessPointSiblings;
import app.nzyme.core.dot11.Dot11;
import app.nzyme.core.dot11.bandits.BanditDefinitions;
import app.nzyme.core.dot11.db.monitoring.MonitoredSSID;
import app.nzyme.core.dot11.db.*;
import app.nzyme.core.dot11.tracks.Track;
import app.nzyme.core.dot11.tracks.TrackDetection;
import app.nzyme.core.dot11.tracks.TrackDetector;
import app.nzyme.core.dot11.tracks.db.TrackDetectorConfig;
import app.nzyme.core.rest.RestHelpers;
import app.nzyme.core.rest.TapDataHandlingResource;
import app.nzyme.core.rest.authentication.AuthenticatedUser;
import app.nzyme.core.rest.responses.dot11.*;
import app.nzyme.core.rest.responses.dot11.devices.Dot11RecognizedDeviceSummaryResponse;
import app.nzyme.core.rest.responses.shared.HistogramValueStructureResponse;
import app.nzyme.core.rest.responses.shared.HistogramValueType;
import app.nzyme.core.rest.responses.shared.TapBasedSignalStrengthResponse;
import app.nzyme.core.rest.responses.shared.ThreeColumnTableHistogramResponse;
import app.nzyme.core.rest.responses.shared.ThreeColumnTableHistogramValueResponse;
import app.nzyme.core.shared.db.TapBasedSignalStrengthResult;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.TimeRangeFactory;
import app.nzyme.core.util.Tools;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.plugin.rest.security.PermissionLevel;
import app.nzyme.plugin.rest.security.RESTSecured;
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

import java.util.*;


@Path("/api/dot11/networks")
@Produces(MediaType.APPLICATION_JSON)
@RESTSecured(PermissionLevel.ANY)
@Tag(name = "Networks", description = "Access points, BSSIDs and SSIDs that taps recorded on the air. "
        + "Use these endpoints to explore the WiFi networks around your taps and their signal behavior.")
public class Dot11NetworksResource extends TapDataHandlingResource {

    private static final Logger LOG = LogManager.getLogger(Dot11NetworksResource.class);

    private static final int SIBLING_HINT_HOURS = 24;

    private final static List<Integer> DEFAULT_X_VALUES = Lists.newArrayList();

    static {
        for (int cnt = -100; cnt < 0; cnt++) {
            DEFAULT_X_VALUES.add(cnt);
        }
    }

    @Inject
    private NzymeNode nzyme;

    @GET
    @Path("/bssids")
    @Operation(operationId = "findDot11Bssids", summary = "List recorded BSSIDs",
            description = "Returns all BSSIDs that the selected taps recorded in the time range, with a summary of "
                    + "their SSIDs, security protocols, fingerprints and client counts. Sorts by average signal "
                    + "strength descending unless you pass a sorting column and direction. A BSSID without an SSID "
                    + "of its own carries the SSIDs of BSSIDs that are likely the same device. That hint is taken "
                    + "from the last 24 hours of the time range and for at most 100 such BSSIDs of a page.")
    @ApiResponse(responseCode = "200", description = "BSSIDs found.",
            content = @Content(schema = @Schema(implementation = BSSIDListResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown sorting column or direction.", content = @Content)
    public Response bssids(@Parameter(hidden = true) @Context SecurityContext sc,
                           @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                           @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                           @Parameter(description = "Page size.") @QueryParam("limit") int limit,
                           @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                           @Parameter(description = "Sorting column. Omit to sort by average signal strength.") @QueryParam("order_column") @Nullable String orderColumnParam,
                           @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                           @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        Dot11.BssidOrderColumn orderColumn = Dot11.BssidOrderColumn.SIGNAL_STRENGTH_AVERAGE;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = Dot11.BssidOrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        List<BSSIDSummaryDetailsResponse> bssids = Lists.newArrayList();
        long total = nzyme.getDot11().countBSSIDs(timeRange, filters, tapUuids);
        List<BSSIDSummary> summaries = nzyme.getDot11().findBSSIDs(
                timeRange,
                filters,
                orderColumn,
                orderDirection,
                limit,
                offset,
                tapUuids
        );

        Map<String, AccessPointSiblings.Siblings> siblings = siblingsOfHiddenBssids(summaries, timeRange, tapUuids);
        Map<String, List<Dot11RecognizedDeviceSummaryResponse>> devices = recognizedDevices(
                summaries, timeRange, tapUuids);

        for (BSSIDSummary bssid : summaries) {
            Optional<MacAddressContextEntry> bssidContext = nzyme.getContextService().findMacAddressContext(
                    bssid.bssid(),
                    authenticatedUser.getOrganizationId(),
                    authenticatedUser.getTenantId()
            );

            bssids.add(BSSIDSummaryDetailsResponse.create(
                    Dot11MacAddressResponse.create(
                            bssid.bssid(),
                            nzyme.getOuiService().lookup(bssid.bssid()).orElse(null),
                            null,
                            bssidContext.map(macAddressContextEntry ->
                                    Dot11MacAddressContextResponse.create(
                                            macAddressContextEntry.name(),
                                            macAddressContextEntry.description(),
                                            macAddressContextEntry.notes()
                                    ))
                                    .orElse(null)
                    ),
                    bssid.securityProtocols(),
                    bssid.signalStrengthAverage(),
                    bssid.firstSeen(),
                    bssid.lastSeen(),
                    bssid.clientCount(),
                    bssid.fingerprints(),
                    bssid.ssids(),
                    bssid.hiddenSSIDFrames() > 0,
                    bssid.infrastructureTypes(),
                    siblings.containsKey(bssid.bssid()) ? siblings.get(bssid.bssid()).ssids() : List.of(),
                    devices.getOrDefault(bssid.bssid().toUpperCase(), List.of())
            ));
        }

        return Response.ok(BSSIDListResponse.create(total, bssids)).build();
    }

    private Map<String, List<Dot11RecognizedDeviceSummaryResponse>> recognizedDevices(List<BSSIDSummary> summaries,
                                                                                      TimeRange timeRange,
                                                                                      List<UUID> tapUuids) {
        Optional<BanditDefinitions> catalog = nzyme.getDot11().bandits().catalog();
        if (catalog.isEmpty() || summaries.isEmpty()) {
            return Map.of();
        }

        Map<String, List<String>> recognized;
        try {
            recognized = nzyme.getDot11().bandits().recognitions().findDefinitionsOfBssids(
                    summaries.stream().map(summary -> summary.bssid().toUpperCase()).toList(), timeRange, tapUuids);
        } catch (Exception e) {
            LOG.warn("Could not look up the recognized devices of BSSIDs.", e);
            return Map.of();
        }

        Map<String, List<Dot11RecognizedDeviceSummaryResponse>> devices = Maps.newHashMap();
        for (Map.Entry<String, List<String>> ofBssid : recognized.entrySet()) {
            devices.put(ofBssid.getKey(),
                    Dot11DeviceDefinitionsResource.summaryResponses(catalog.get(), ofBssid.getValue()));
        }

        return devices;
    }

    // A hint next to rows without a name. The list is returned without it if the lookup fails or takes too long.
    private Map<String, AccessPointSiblings.Siblings> siblingsOfHiddenBssids(List<BSSIDSummary> summaries,
                                                                            TimeRange timeRange,
                                                                            List<UUID> tapUuids) {
        List<String> hidden = summaries.stream()
                .filter(summary -> summary.ssids().isEmpty())
                .map(BSSIDSummary::bssid)
                .toList();

        if (hidden.isEmpty()) {
            return Map.of();
        }

        DateTime to = timeRange.to().isAfterNow() ? DateTime.now() : timeRange.to();
        DateTime from = to.minusHours(SIBLING_HINT_HOURS);

        try {
            return nzyme.getDot11().accessPointSiblings().find(
                    hidden,
                    TimeRange.create(from.isBefore(timeRange.from()) ? timeRange.from() : from, to, false),
                    tapUuids
            );
        } catch (Exception e) {
            LOG.warn("Could not look up likely same devices of BSSIDs without SSID.", e);
            return Map.of();
        }
    }

    @GET
    @Path("/bssids/show/{bssid}/siblings")
    @Operation(operationId = "findDot11BssidSiblings", summary = "List BSSIDs that are likely the same device",
            description = "Returns the other BSSIDs that the selected taps recorded in the time range and whose "
                    + "address differs from this one only in the first octet and the lower half of the last octet, "
                    + "with the SSIDs they advertised. Devices derive the addresses of their virtual access points "
                    + "this way. The address is chosen by the sender, so this is a hint and no proof. At most 50 "
                    + "BSSIDs are returned, those seen last first. With without_ssid_only, only BSSIDs that "
                    + "advertised no SSID in the time range are returned, which are the hidden networks of the device.")
    @ApiResponse(responseCode = "200", description = "Siblings found. The list is empty if there are none.",
            content = @Content(schema = @Schema(implementation = AccessPointSiblingsResponse.class)))
    @ApiResponse(responseCode = "400", description = "The BSSID is not a MAC address.", content = @Content)
    public Response bssidSiblings(@Parameter(hidden = true) @Context SecurityContext sc,
                                  @Parameter(description = "BSSID MAC address.") @PathParam("bssid") String bssidParam,
                                  @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                  @Parameter(description = "Only return BSSIDs that advertised no SSID in the time range.") @QueryParam("without_ssid_only") boolean withoutSsidOnly,
                                  @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        if (!Tools.isValidMacAddress(bssidParam)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        AccessPointSiblings.Siblings found = nzyme.getDot11().accessPointSiblings()
                .findOf(bssidParam, timeRange, tapUuids, withoutSsidOnly);

        List<AccessPointSiblingResponse> siblings = Lists.newArrayList();
        for (AccessPointSiblings.Sibling sibling : found.siblings()) {
            siblings.add(AccessPointSiblingResponse.create(
                    Dot11MacAddressResponse.create(
                            sibling.bssid(),
                            nzyme.getOuiService().lookup(sibling.bssid()).orElse(null),
                            null,
                            nzyme.getContextService()
                                    .findMacAddressContext(sibling.bssid(), authenticatedUser.getOrganizationId(),
                                            authenticatedUser.getTenantId())
                                    .map(context -> Dot11MacAddressContextResponse.create(
                                            context.name(), context.description(), context.notes()
                                    ))
                                    .orElse(null)
                    ),
                    sibling.ssids(),
                    sibling.lastSeen()
            ));
        }

        return Response.ok(AccessPointSiblingsResponse.create(siblings, found.limited())).build();
    }

    @GET
    @Path("/bssids/show/{bssid}")
    @Operation(operationId = "findDot11Bssid", summary = "Get details of a BSSID",
            description = "Looks the BSSID up over all time, not a selected time range. Includes the channels it "
                    + "declared, most frames first, the frequencies taps recorded it on, the clients that connected "
                    + "to it in the last 24 hours and the signal strength each tap recorded in the last 15 minutes. "
                    + "The list of clients is limited to the 500 clients seen last: clients_total is the number of "
                    + "all clients in the last 24 hours, and so is client_count of the summary.")
    @ApiResponse(responseCode = "200", description = "BSSID found.",
            content = @Content(schema = @Schema(implementation = BSSIDDetailsResponse.class)))
    @ApiResponse(responseCode = "404", description = "No tap the user can access recorded this BSSID.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The selected taps hold more reports of the BSSID than can be read in time.", content = @Content)
    public Response bssid(@Parameter(hidden = true) @Context SecurityContext sc,
                          @Parameter(description = "BSSID MAC address.") @PathParam("bssid") @NotEmpty String bssidParam,
                          @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);

        Optional<BSSIDSummary> bssidResult;
        Dot11.LatestClients latestClients;
        try {
            bssidResult = nzyme.getDot11().findBSSID(bssidParam, TimeRangeFactory.allTime(), tapUuids);

            if (bssidResult.isEmpty()) {
                return Response.status(Response.Status.NOT_FOUND).build();
            }

            latestClients = nzyme.getDot11().findLatestClientsOfBSSID(
                    bssidResult.get().bssid(),
                    TimeRange.create(DateTime.now().minusHours(24), DateTime.now(), false),
                    tapUuids
            );
        } catch (TooMuchDataException e) {
            return Response.status(422).build();
        }

        BSSIDSummary bssid = bssidResult.get();

        Optional<MacAddressContextEntry> bssidContext = nzyme.getContextService().findMacAddressContext(
                bssid.bssid(),
                authenticatedUser.getOrganizationId(),
                authenticatedUser.getTenantId()
        );

        BSSIDSummaryDetailsResponse summary = BSSIDSummaryDetailsResponse.create(
                Dot11MacAddressResponse.create(
                        bssid.bssid(),
                        nzyme.getOuiService().lookup(bssid.bssid()).orElse(null),
                        null,
                        bssidContext.map(macAddressContextEntry ->
                                        Dot11MacAddressContextResponse.create(
                                                macAddressContextEntry.name(),
                                                macAddressContextEntry.description(),
                                                macAddressContextEntry.notes()
                                        ))
                                .orElse(null)
                ),
                bssid.securityProtocols(),
                bssid.signalStrengthAverage(),
                bssid.firstSeen(),
                bssid.lastSeen(),
                latestClients.total(),
                bssid.fingerprints(),
                bssid.ssids(),
                bssid.hiddenSSIDFrames() > 0,
                bssid.infrastructureTypes(),
                List.of(),
                List.of()
        );

        Map<String, Optional<MacAddressContextEntry>> clientContexts = nzyme.getContextService().findMacAddressContexts(
                latestClients.clients(),
                authenticatedUser.getOrganizationId(),
                authenticatedUser.getTenantId()
        );

        List<BSSIDClientDetails> clients = Lists.newArrayList();
        for (String mac : latestClients.clients()) {
            Optional<MacAddressContextEntry> clientContext = clientContexts.getOrDefault(mac, Optional.empty());

            clients.add(BSSIDClientDetails.create(Dot11MacAddressResponse.create(
                    mac,
                    nzyme.getOuiService().lookup(mac).orElse(null),
                    Tools.macAddressIsRandomized(mac),
                    clientContext.map(macAddressContextEntry ->
                                    Dot11MacAddressContextResponse.create(
                                            macAddressContextEntry.name(),
                                            macAddressContextEntry.description(),
                                            macAddressContextEntry.notes()
                                    ))
                            .orElse(null)
            )));
        }

        List<TapBasedSignalStrengthResponse> signalStrength = Lists.newArrayList();
        for (TapBasedSignalStrengthResult ss : nzyme.getDot11()
                .findBSSIDSignalStrengthPerTap(bssid.bssid(), TimeRange.create(DateTime.now().minusMinutes(15), DateTime.now(), false), tapUuids)) {
            signalStrength.add(TapBasedSignalStrengthResponse.create(ss.tapUuid(), ss.tapName(), ss.signalStrength()));
        }

        Set<Integer> frequencies = Sets.newTreeSet();
        bssid.frequencies().stream().filter(Objects::nonNull).forEach(frequencies::add);
        frequencies.addAll(nzyme.getDot11()
                .findTapFrequenciesOfHiddenNetwork(bssid.bssid(), TimeRangeFactory.allTime(), tapUuids));

        return Response.ok(BSSIDDetailsResponse.create(
                summary,
                clients,
                latestClients.total(),
                Dot11.BSSID_CLIENTS_LIMIT,
                signalStrength,
                Lists.newArrayList(frequencies),
                nzyme.getDot11().findDeclaredChannelsOfBSSID(bssidParam, TimeRangeFactory.allTime(), tapUuids)
                        .stream()
                        .map(DeclaredChannel::frequency)
                        .toList()
        )).build();
    }

    @GET
    @Path("/bssids/show/{bssid}/fingerprints")
    @Operation(operationId = "findDot11BssidFingerprints", summary = "List the fingerprints of a BSSID",
            description = "Returns the fingerprints the selected taps recorded for the BSSID in the time range, the "
                    + "one held by the most reports first, and for every other one the parameters in which it "
                    + "differs from that most common fingerprint and the resolutions at which the two are the same. "
                    + "At most 50 fingerprints are returned.")
    @ApiResponse(responseCode = "200", description = "Fingerprints found. The list is empty if there are none.",
            content = @Content(schema = @Schema(implementation = BSSIDFingerprintsResponse.class)))
    @ApiResponse(responseCode = "400", description = "The BSSID is not a MAC address.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The time range holds more reports than can be read in time.", content = @Content)
    public Response bssidFingerprints(@Parameter(hidden = true) @Context SecurityContext sc,
                                      @Parameter(description = "BSSID MAC address.") @PathParam("bssid") String bssidParam,
                                      @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                      @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        if (!Tools.isValidMacAddress(bssidParam)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Fingerprints fingerprints = nzyme.getDot11().fingerprints();

        List<Fingerprints.Observation> observations;
        try {
            observations = fingerprints.findObservationsOfBSSID(bssidParam.toUpperCase(), timeRange, tapUuids);
        } catch (TooMuchDataException e) {
            return Response.status(422).build();
        }

        return Response.ok(fingerprintsResponse(fingerprints, observations, tapUuids)).build();
    }

    @GET
    @Path("/bssids/show/{bssid}/ssids/show/{ssid}/fingerprints")
    @Operation(operationId = "findDot11SsidFingerprints", summary = "List the fingerprints of an SSID of a BSSID",
            description = "Returns the fingerprints the selected taps recorded for one SSID as advertised by one "
                    + "BSSID in the time range, the one held by the most reports first, and for every other one the "
                    + "parameters in which it differs from that most common fingerprint and the resolutions at "
                    + "which the two are the same. At most 50 fingerprints are returned. Taps report the frame "
                    + "types of a fingerprint per BSSID: where a tap report holds several fingerprints for the "
                    + "SSID, in_beacons and in_probe_responses are those of the BSSID in that report, as far as "
                    + "the SSID was sent in such frames.")
    @ApiResponse(responseCode = "200", description = "Fingerprints found. The list is empty if there are none.",
            content = @Content(schema = @Schema(implementation = BSSIDFingerprintsResponse.class)))
    @ApiResponse(responseCode = "400", description = "The BSSID is not a MAC address.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The time range holds more reports than can be read in time.", content = @Content)
    public Response ssidFingerprints(@Parameter(hidden = true) @Context SecurityContext sc,
                                     @Parameter(description = "BSSID MAC address.") @PathParam("bssid") String bssidParam,
                                     @Parameter(description = "SSID name.") @PathParam("ssid") String ssid,
                                     @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                     @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        if (!Tools.isValidMacAddress(bssidParam)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Fingerprints fingerprints = nzyme.getDot11().fingerprints();

        List<Fingerprints.Observation> observations;
        try {
            observations = fingerprints.findObservationsOfSSID(bssidParam.toUpperCase(), ssid, timeRange, tapUuids);
        } catch (TooMuchDataException e) {
            return Response.status(422).build();
        }

        return Response.ok(fingerprintsResponse(fingerprints, observations, tapUuids)).build();
    }

    private static BSSIDFingerprintsResponse fingerprintsResponse(Fingerprints fingerprints,
                                                                  List<Fingerprints.Observation> observations,
                                                                  List<UUID> tapUuids) {
        boolean limited = observations.size() > Fingerprints.MAX_FINGERPRINTS_OF_BSSID;
        if (limited) {
            observations = observations.subList(0, Fingerprints.MAX_FINGERPRINTS_OF_BSSID);
        }

        Map<String, FingerprintParameters> known = fingerprints.findParameters(
                observations.stream().map(Fingerprints.Observation::fingerprint).toList(), tapUuids
        );
        FingerprintParameters mostCommon = observations.isEmpty() ? null : known.get(observations.get(0).fingerprint());

        List<BSSIDFingerprintResponse> response = Lists.newArrayList();
        for (Fingerprints.Observation observation : observations) {
            FingerprintParameters parameters = known.get(observation.fingerprint());

            List<FingerprintParameterReferenceResponse> differences = null;
            List<String> matchingResolutions = null;
            if (parameters != null && mostCommon != null) {
                differences = parameters.differences(mostCommon).stream()
                        .map(Dot11NetworksResource::fingerprintParameterReference)
                        .toList();
                matchingResolutions = Arrays.stream(FingerprintResolution.values())
                        .filter(resolution -> parameters.matches(mostCommon, resolution))
                        .map(Enum::name)
                        .toList();
            }

            response.add(BSSIDFingerprintResponse.create(
                    observation.fingerprint(),
                    observation.firstSeen(),
                    observation.lastSeen(),
                    observation.reports(),
                    observation.inBeacons(),
                    observation.inProbeResponses(),
                    parameters != null,
                    differences,
                    matchingResolutions
            ));
        }

        return BSSIDFingerprintsResponse.create(response, limited, Fingerprints.MAX_FINGERPRINTS_OF_BSSID);
    }

    @GET
    @Path("/fingerprints/show/{fingerprint}")
    @Operation(operationId = "findDot11Fingerprint", summary = "Get the parameters of an access point fingerprint",
            description = "Returns the parameter values a fingerprint was built from, as one of the selected taps "
                    + "reported them, with the fields that can be decoded from them, and the fingerprint at every "
                    + "resolution. A fingerprint is the SHA-256 hash of its parameter values in the order returned, each "
                    + "behind its length in bytes as a 32 bit little-endian number.")
    @ApiResponse(responseCode = "200", description = "Fingerprint returned. Its parameters are empty if no selected tap reported them.",
            content = @Content(schema = @Schema(implementation = FingerprintDetailsResponse.class)))
    @ApiResponse(responseCode = "400", description = "Not a fingerprint.", content = @Content)
    public Response fingerprint(@Parameter(hidden = true) @Context SecurityContext sc,
                                @Parameter(description = "The fingerprint, 64 hexadecimal characters.") @PathParam("fingerprint") String fingerprint,
                                @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and no parameters are found.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);

        if (!FingerprintParameters.isFingerprint(fingerprint)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        FingerprintParameters parameters = nzyme.getDot11().fingerprints()
                .findParameters(List.of(fingerprint), tapUuids)
                .get(fingerprint);

        if (parameters == null) {
            return Response.ok(FingerprintDetailsResponse.create(fingerprint, false, List.of(), List.of(), null)).build();
        }

        List<FingerprintParameterResponse> parameterResponses = Lists.newArrayList();
        for (FingerprintParameter parameter : FingerprintParameter.values()) {
            byte[] value = parameters.value(parameter);

            parameterResponses.add(FingerprintParameterResponse.create(
                    parameter.id(),
                    parameter.title(),
                    parameters.hexValue(parameter),
                    FingerprintParameterDecoder.summary(parameter, value),
                    FingerprintParameterDecoder.fields(parameter, value).stream()
                            .map(field -> FingerprintFieldResponse.create(field.name(), field.value()))
                            .toList()
            ));
        }

        List<FingerprintResolutionResponse> resolutions = Lists.newArrayList();
        for (FingerprintResolution resolution : FingerprintResolution.values()) {
            resolutions.add(FingerprintResolutionResponse.create(
                    resolution.name(),
                    resolution.title(),
                    parameters.fingerprint(resolution),
                    resolution.excluded().stream().map(Dot11NetworksResource::fingerprintParameterReference).toList(),
                    FingerprintExcludedFieldsResponse.of(resolution)
            ));
        }

        return Response.ok(FingerprintDetailsResponse.create(
                fingerprint, true, parameterResponses, resolutions, parameters.shareable()
        )).build();
    }

    @GET
    @Path("/fingerprints/compare")
    @Operation(operationId = "compareDot11Fingerprints", summary = "Compare two access point fingerprints",
            description = "Returns, for every parameter that fingerprints are built from, the value of both "
                    + "fingerprints as the selected taps reported them, whether the values differ and the decoded "
                    + "fields that differ, and for every resolution whether the two are the same fingerprint at it. "
                    + "Use it to find the element of the frames of an access point that made its fingerprint change.")
    @ApiResponse(responseCode = "200", description = "Comparison returned. It holds no parameters unless the parameters of both fingerprints are known.",
            content = @Content(schema = @Schema(implementation = FingerprintComparisonResponse.class)))
    @ApiResponse(responseCode = "400", description = "One of the two is not a fingerprint.", content = @Content)
    public Response compareFingerprints(@Parameter(hidden = true) @Context SecurityContext sc,
                                        @Parameter(description = "A fingerprint, 64 hexadecimal characters.") @QueryParam("left") String left,
                                        @Parameter(description = "The fingerprint to compare it to, 64 hexadecimal characters.") @QueryParam("right") String right,
                                        @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and no parameters are found.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);

        if (!FingerprintParameters.isFingerprint(left) || !FingerprintParameters.isFingerprint(right)) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        Map<String, FingerprintParameters> known = nzyme.getDot11().fingerprints()
                .findParameters(List.of(left, right), tapUuids);
        FingerprintParameters leftParameters = known.get(left);
        FingerprintParameters rightParameters = known.get(right);

        if (leftParameters == null || rightParameters == null) {
            return Response.ok(FingerprintComparisonResponse.create(
                    left, right, leftParameters != null, rightParameters != null, List.of(), List.of(), null
            )).build();
        }

        return Response.ok(FingerprintComparisons.between(leftParameters, rightParameters)).build();
    }

    private static FingerprintParameterReferenceResponse fingerprintParameterReference(FingerprintParameter parameter) {
        return FingerprintParameterReferenceResponse.create(parameter.id(), parameter.title());
    }

    @GET
    @Path("/bssids/show/{bssid}/signal/waterfall")
    @Operation(operationId = "findDot11BssidSignalWaterfall", summary = "Get signal waterfall of a BSSID",
            description = "Returns a signal strength heatmap of the BSSID on one frequency. Exactly one tap must be "
                    + "selected because signal strength is only comparable within a single tap. Track detection is "
                    + "not performed here and no tracks are returned.",
            externalDocs = @ExternalDocumentation(description = "Signal tracks in the Nzyme documentation",
                    url = "https://go.nzyme.org/wifi-network-monitoring-signal-tracks"))
    @ApiResponse(responseCode = "200", description = "Waterfall data found.",
            content = @Content(schema = @Schema(implementation = SignalWaterfallResponse.class)))
    @ApiResponse(responseCode = "400", description = "Not exactly one tap was selected.", content = @Content)
    public Response bssidSignalWaterfall(@Parameter(hidden = true) @Context SecurityContext sc,
                                         @Parameter(description = "BSSID MAC address.") @PathParam("bssid") String bssid,
                                         @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                         @Parameter(description = "Frequency in MHz.") @QueryParam("frequency") int frequency,
                                         @Parameter(description = "UUID of exactly one tap to include.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        if (tapUuids.size() != 1) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        // Track detector config. Pull related org from tap (access was checked above and count is 1)
        @SuppressWarnings("OptionalGetWithoutIsPresent")
        Tap tap = nzyme.getTapManager().findTap(tapUuids.get(0)).get();

        List<SignalTrackHistogramEntry> signals = nzyme.getDot11().getBSSIDSignalStrengthWaterfall(
                bssid, frequency, timeRange, tap.uuid()
        );

        TrackDetector.TrackDetectorHeatmapData heatmap = TrackDetector.toChartAxisMaps(signals);

        return Response.ok(
                SignalWaterfallResponse.create(
                        heatmap.z(),
                        DEFAULT_X_VALUES,
                        heatmap.y(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                )
        ).build();
    }

    @GET
    @Path("/bssids/show/{bssid}/advertisements/histogram")
    @Operation(operationId = "findDot11BssidAdvertisementHistogram", summary = "Get advertisement histogram of a BSSID",
            description = "Returns the number of beacons and probe responses the BSSID sent per time bucket. The "
                    + "bucket size is derived from the time range. Buckets without data are missing from the result.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = AdvertisementHistogramResponse.class)))
    public Response bssidAdvertisementHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                                @Parameter(description = "BSSID MAC address.") @PathParam("bssid") String bssid,
                                                @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                                @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        Bucketing.BucketingConfiguration bucketing = Bucketing.getConfig(timeRange);

        Map<DateTime, AdvertisementHistogramValueResponse> response = Maps.newTreeMap();
        for (Dot11AdvertisementHistogramEntry entry : nzyme.getDot11()
                .getBSSIDAdvertisementHistogram(bssid, timeRange, bucketing, tapUuids)) {
            response.put(
                    entry.bucket(),
                    AdvertisementHistogramValueResponse.create(
                            entry.bucket(),
                            entry.beacons(),
                            entry.probeResponses()
                    )
            );
        }

        return Response.ok(AdvertisementHistogramResponse.create(response)).build();
    }

    @GET
    @Path("/bssids/show/{bssid}/frequencies/histogram")
    @Operation(operationId = "findDot11BssidChannelHistogram", summary = "List active channels of a BSSID",
            description = "Returns the channels the BSSID declared as its own in the time range, with the number "
                    + "of beacon and probe response frames that declared each, and the frequencies taps were tuned to "
                    + "when they recorded it, with the number of frames and bytes recorded on each. Taps also record "
                    + "frames of neighboring channels, so the tap frequencies are not the channels of the BSSID.",
            externalDocs = @ExternalDocumentation(description = "Channels in the Nzyme documentation",
                    url = "https://go.nzyme.org/wifi-channels"))
    @ApiResponse(responseCode = "200", description = "Channels found.",
            content = @Content(schema = @Schema(implementation = ActiveChannelListResponse.class)))
    public Response bssidActiveChannelHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                                @Parameter(description = "BSSID MAC address.") @PathParam("bssid") String bssid,
                                                @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                                @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        return Response.ok(ActiveChannelListResponse.create(
                declaredChannels(nzyme.getDot11().findDeclaredChannelsOfBSSID(bssid, timeRange, tapUuids)),
                tapFrequencies(nzyme.getDot11().getBSSIDChannelUsageHistogram(bssid, timeRange, tapUuids))
        )).build();
    }

    @GET
    @Path("/bssids/show/{bssid}/ssids")
    @Operation(operationId = "findDot11BssidSsids", summary = "List SSIDs advertised by a BSSID",
            description = "Returns one entry per SSID and channel that its beacon and probe response frames "
                    + "declared, with the number of frames that declared it. Each entry is flagged if its channel is "
                    + "the most active one for that SSID. An SSID that was only recorded before taps reported "
                    + "declared channels has one entry without a channel.")
    @ApiResponse(responseCode = "200", description = "SSIDs found.",
            content = @Content(schema = @Schema(implementation = SSIDChannelListResponse.class)))
    @ApiResponse(responseCode = "404", description = "The BSSID was not recorded in the time range.", content = @Content)
    public Response bssidSSIDs(@Parameter(hidden = true) @Context SecurityContext sc,
                               @Parameter(description = "BSSID MAC address.") @PathParam("bssid") String bssid,
                               @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                               @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        if (!nzyme.getDot11().bssidExist(bssid, timeRange, tapUuids)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        List<SSIDChannelDetails> ssids = nzyme.getDot11().findSSIDPerChannelsOfBSSID(timeRange, bssid, tapUuids);

        Map<String, Long> mostFrames = Maps.newHashMap();
        for (SSIDChannelDetails ssid : ssids) {
            mostFrames.merge(ssid.ssid(), ssid.totalFrames(), Math::max);
        }

        List<SSIDChannelDetailsResponse> ssidsResult = Lists.newArrayList();
        for (SSIDChannelDetails ssid : ssids) {
            ssidsResult.add(SSIDChannelDetailsResponse.create(
                    ssid.ssid(),
                    ssid.frequency(),
                    ssid.frequency() == null ? null : Dot11.frequencyToChannel(ssid.frequency()),
                    ssid.signalStrengthAverage(),
                    ssid.totalFrames(),
                    ssid.frequency() != null && mostFrames.get(ssid.ssid()) == ssid.totalFrames(),
                    ssid.securityProtocols(),
                    ssid.infrastructureTypes(),
                    ssid.isWps(),
                    ssid.lastSeen()
            ));
        }

        return Response.ok(SSIDChannelListResponse.create(ssidsResult)).build();
    }

    @GET
    @Path("/bssids/fingerprints/histogram")
    @Operation(operationId = "findDot11BssidFingerprintDistribution", summary = "Count the fingerprints of the BSSIDs of a search",
            description = "Returns how the BSSIDs that match the filters spread over fingerprints at one fingerprint "
                    + "resolution: the number of distinct fingerprints, how many of them only one BSSID has, how "
                    + "many BSSIDs have more than one, and a page of fingerprints with the number of BSSIDs and "
                    + "distinct SSIDs each one was recorded for. Takes the same time range, filters and taps as "
                    + "the BSSID list. At a lower resolution, a BSSID is only counted if a selected tap reported "
                    + "the parameters of one of its fingerprints. Fingerprints on the most BSSIDs come first by "
                    + "default.")
    @ApiResponse(responseCode = "200", description = "Fingerprints counted.",
            content = @Content(schema = @Schema(implementation = FingerprintDistributionResponse.class)))
    @ApiResponse(responseCode = "400", description = "Unknown resolution, sorting column or direction.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The time range holds more data than can be summarized within 30 seconds. Select a shorter time range or fewer taps.", content = @Content)
    public Response bssidFingerprintDistribution(@Parameter(hidden = true) @Context SecurityContext sc,
                                                 @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                                 @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                                                 @Parameter(description = "Fingerprint resolution: HIGH, MEDIUM or LOW. Defaults to HIGH.") @QueryParam("resolution") @Nullable String resolutionParam,
                                                 @Parameter(description = "Sorting column: KEY (fingerprint), VALUE1 (BSSIDs) or VALUE2 (SSIDs). Defaults to VALUE1. Ignored without a sorting direction.") @QueryParam("order_column") @Nullable String orderColumnParam,
                                                 @Parameter(description = "Sorting direction, ASC or DESC.") @QueryParam("order_direction") @Nullable String orderDirectionParam,
                                                 @Parameter(description = "Page size. 25 if not set, 250 at most.") @QueryParam("limit") int limit,
                                                 @Parameter(description = "Page offset.") @QueryParam("offset") int offset,
                                                 @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        Optional<FingerprintResolution> resolution = resolutionParam == null
                ? Optional.of(FingerprintResolution.HIGH) : FingerprintResolution.ofName(resolutionParam);
        if (resolution.isEmpty()) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        ThreeColumnWithKeyHistogramOrderColumn orderColumn = ThreeColumnWithKeyHistogramOrderColumn.VALUE1;
        OrderDirection orderDirection = OrderDirection.DESC;
        if (orderColumnParam != null && orderDirectionParam != null) {
            try {
                orderColumn = ThreeColumnWithKeyHistogramOrderColumn.valueOf(orderColumnParam.toUpperCase());
                orderDirection = OrderDirection.valueOf(orderDirectionParam.toUpperCase());
            } catch (IllegalArgumentException e) {
                return Response.status(Response.Status.BAD_REQUEST).build();
            }
        }

        Fingerprints.Distribution distribution;
        try {
            distribution = nzyme.getDot11().fingerprints().findDistribution(
                    timeRange, filters, resolution.get(), orderColumn, orderDirection, RestHelpers.pageSize(limit),
                    Math.max(offset, 0), tapUuids
            );
        } catch (TooMuchDataException e) {
            return Response.status(422).build();
        }

        List<ThreeColumnTableHistogramValueResponse> values = Lists.newArrayList();
        for (Fingerprints.FingerprintAccessPoints fingerprint : distribution.page()) {
            values.add(ThreeColumnTableHistogramValueResponse.create(
                    HistogramValueStructureResponse.create(fingerprint.fingerprint(), HistogramValueType.MACHINE_DATA, null),
                    HistogramValueStructureResponse.create(fingerprint.accessPoints(), HistogramValueType.INTEGER, null),
                    HistogramValueStructureResponse.create(fingerprint.ssids(), HistogramValueType.INTEGER, null),
                    fingerprint.fingerprint().substring(0, Math.min(12, fingerprint.fingerprint().length()))
            ));
        }

        return Response.ok(FingerprintDistributionResponse.create(
                resolution.get().name(),
                distribution.accessPoints(),
                distribution.countedAccessPoints(),
                distribution.fingerprints(),
                distribution.fingerprintsOfOneAccessPoint(),
                distribution.accessPointsWithSeveralFingerprints(),
                ThreeColumnTableHistogramResponse.create(distribution.fingerprints(), true, values)
        )).build();
    }

    @GET
    @Path("/bssids/histogram")
    @Operation(operationId = "findDot11NetworksHistogram", summary = "Get BSSID and SSID count histogram",
            description = "Returns how many distinct BSSIDs and SSIDs the selected taps recorded per time bucket. The "
                    + "response also carries the bucket size in milliseconds.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = BSSIDAndSSIDHistogramResponse.class)))
    public Response histogram(@Parameter(hidden = true) @Context SecurityContext sc,
                              @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                              @Parameter(description = "JSON encoded filter definition as produced by the web interface filter builder.") @QueryParam("filters") String filtersParameter,
                              @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);
        Filters filters = parseFilters(filtersParameter, sc);

        Bucketing.BucketingConfiguration bucketing = Bucketing.getConfig(timeRange);

        Map<DateTime, BSSIDAndSSIDHistogramValueResponse> response = Maps.newTreeMap();
        for (BSSIDAndSSIDCountHistogramEntry h : nzyme.getDot11()
                .getBSSIDAndSSIDCountHistogram(timeRange, bucketing, filters, tapUuids)) {
            response.put(
                    h.bucket(),
                    BSSIDAndSSIDHistogramValueResponse.create(
                            h.bucket(),
                            h.bssidCount(),
                            h.ssidCount()
                    )
            );
        }

        return Response.ok(BSSIDAndSSIDHistogramResponse.create(response, bucketing.bucketSizeMs())).build();
    }

    @GET
    @Path("/bssids/show/{bssid}/ssids/show/{ssid}")
    @Operation(operationId = "findDot11Ssid", summary = "Get details of an SSID of a BSSID",
            description = "Returns declared channels, tap frequencies, frame and byte counts, security suites, "
                    + "fingerprints and connected clients of one SSID as advertised by one BSSID. Channels are "
                    + "ordered by the number of frames that declared them, most first. Country codes are what the "
                    + "beacons and probe responses carried, with frame counts, most first: NONE stands for "
                    + "frames without a country code and INVALID for frames whose country is not a code. The "
                    + "signal strength per tap covers the last 15 minutes regardless of the time range. The list "
                    + "of clients is limited to the 500 clients seen last: access_point_clients_total is the "
                    + "number of all clients in the time range.")
    @ApiResponse(responseCode = "200", description = "SSID found.",
            content = @Content(schema = @Schema(implementation = SSIDDetailsResponse.class)))
    @ApiResponse(responseCode = "404", description = "This BSSID did not advertise this SSID in the time range.", content = @Content)
    @ApiResponse(responseCode = "422", description = "The time range holds more reports than can be read in time.", content = @Content)
    public Response ssidOfBSSID(@Parameter(hidden = true) @Context SecurityContext sc,
                                @Parameter(description = "BSSID MAC address.") @PathParam("bssid") String bssid,
                                @Parameter(description = "SSID name.") @PathParam("ssid") String ssid,
                                @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        Optional<SSIDDetails> dbResult;
        try {
            dbResult = nzyme.getDot11().findSSIDDetails(timeRange, bssid, ssid, tapUuids);
        } catch (TooMuchDataException e) {
            return Response.status(422).build();
        }

        if (dbResult.isEmpty()) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }

        SSIDDetails ssidDetails = dbResult.get();

        List<SecuritySuitesResponse> securitySuites = Lists.newArrayList();
        for (Dot11SecuritySuiteJson suite : ssidDetails.securitySuites()) {
            if (suite == null) {
                continue;
            }

            securitySuites.add(SecuritySuitesResponse.create(
                    suite.pairwiseCiphers(),
                    suite.groupCipher(),
                    suite.keyManagementModes(),
                    suite.pmfMode(),
                    suite.operatingChannelValidation(),
                    suite.beaconProtection(),
                    Dot11.securitySuitesToIdentifier(suite)
            ));
        }

        Map<String, Optional<MacAddressContextEntry>> clientContexts = nzyme.getContextService().findMacAddressContexts(
                ssidDetails.accessPointClients(),
                authenticatedUser.getOrganizationId(),
                authenticatedUser.getTenantId()
        );

        List<BSSIDClientDetails> accessPointClients = Lists.newArrayList();
        for (String mac : ssidDetails.accessPointClients()) {
            Optional<MacAddressContextEntry> clientContext = clientContexts.getOrDefault(mac, Optional.empty());

            accessPointClients.add(BSSIDClientDetails.create(Dot11MacAddressResponse.create(
                    mac,
                    nzyme.getOuiService().lookup(mac).orElse(null),
                    Tools.macAddressIsRandomized(mac),
                    clientContext.map(macAddressContextEntry ->
                                    Dot11MacAddressContextResponse.create(
                                            macAddressContextEntry.name(),
                                            macAddressContextEntry.description(),
                                            macAddressContextEntry.notes()
                                    ))
                            .orElse(null)
            )));
        }

        List<TapBasedSignalStrengthResponse> signalStrength = Lists.newArrayList();
        for (TapBasedSignalStrengthResult ss : nzyme.getDot11()
                .findBSSIDSignalStrengthPerTap(bssid, TimeRange.create(DateTime.now().minusMinutes(15), DateTime.now(), false), tapUuids)) {
            signalStrength.add(TapBasedSignalStrengthResponse.create(ss.tapUuid(), ss.tapName(), ss.signalStrength()));
        }

        Optional<MacAddressContextEntry> bssidContext = nzyme.getContextService().findMacAddressContext(
                bssid,
                authenticatedUser.getOrganizationId(),
                authenticatedUser.getTenantId()
        );

        SSIDDetailsResponse response = SSIDDetailsResponse.create(
                Dot11MacAddressResponse.create(
                        bssid,
                        nzyme.getOuiService().lookup(bssid).orElse(null),
                        null,
                        bssidContext.map(macAddressContextEntry ->
                                        Dot11MacAddressContextResponse.create(
                                                macAddressContextEntry.name(),
                                                macAddressContextEntry.description(),
                                                macAddressContextEntry.notes()
                                        ))
                                .orElse(null)
                ),
                ssidDetails.ssid(),
                ssidDetails.frequencies(),
                nzyme.getDot11().findDeclaredChannelsOfSSID(bssid, ssid, timeRange, tapUuids)
                        .stream()
                        .map(DeclaredChannel::frequency)
                        .toList(),
                ssidDetails.signalStrengthAverage(),
                ssidDetails.totalFrames(),
                ssidDetails.totalBytes(),
                ssidDetails.securityProtocols(),
                ssidDetails.fingerprints(),
                accessPointClients,
                ssidDetails.accessPointClientCount(),
                Dot11.BSSID_CLIENTS_LIMIT,
                ssidDetails.rates(),
                ssidDetails.infrastructureTypes(),
                securitySuites,
                ssidDetails.isWps(),
                signalStrength,
                ssidDetails.lastSeen(),
                nzyme.getDot11().findCountryCodesOfSSID(bssid, ssid, timeRange, tapUuids)
                        .stream()
                        .filter(c -> CountryCodes.isValue(c.countryCode()))
                        .map(c -> SSIDCountryCodeResponse.create(c.countryCode(), c.frames()))
                        .toList()
        );

        return Response.ok(response).build();
    }

    @GET
    @Path("/bssids/show/{bssid}/ssids/show/{ssid}/advertisements/histogram")
    @Operation(operationId = "findDot11SsidAdvertisementHistogram", summary = "Get advertisement histogram of an SSID",
            description = "Returns the number of beacons and probe responses that carried this SSID per time bucket. "
                    + "Buckets without data are missing from the result.")
    @ApiResponse(responseCode = "200", description = "Histogram found.",
            content = @Content(schema = @Schema(implementation = AdvertisementHistogramResponse.class)))
    public Response ssidOfBSSIDAdvertisementHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                                      @Parameter(description = "BSSID MAC address.") @PathParam("bssid") String bssid,
                                                      @Parameter(description = "SSID name.") @PathParam("ssid") String ssid,
                                                      @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                                      @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        Bucketing.BucketingConfiguration bucketing = Bucketing.getConfig(timeRange);

        Map<DateTime, AdvertisementHistogramValueResponse> response = Maps.newTreeMap();
        for (Dot11AdvertisementHistogramEntry entry : nzyme.getDot11()
                .getSSIDAdvertisementHistogram(bssid, ssid, timeRange, bucketing, tapUuids)) {
            response.put(
                    entry.bucket(),
                    AdvertisementHistogramValueResponse.create(
                            entry.bucket(),
                            entry.beacons(),
                            entry.probeResponses()
                    )
            );
        }

        return Response.ok(AdvertisementHistogramResponse.create(response)).build();
    }

    @GET
    @Path("/bssids/show/{bssid}/ssids/show/{ssid}/frequencies/histogram")
    @Operation(operationId = "findDot11SsidChannelHistogram", summary = "List active channels of an SSID",
            description = "Returns the channels this SSID of this BSSID declared as its own in the time range, "
                    + "with the number of beacon and probe response frames that declared each, and the frequencies "
                    + "taps were tuned to when they recorded it, with the number of frames and bytes recorded on "
                    + "each. Taps also record frames of neighboring channels, so the tap frequencies are not the "
                    + "channels of the SSID.",
            externalDocs = @ExternalDocumentation(description = "Channels in the Nzyme documentation",
                    url = "https://go.nzyme.org/wifi-channels"))
    @ApiResponse(responseCode = "200", description = "Channels found.",
            content = @Content(schema = @Schema(implementation = ActiveChannelListResponse.class)))
    public Response ssidOfBSSIDActiveChannelHistogram(@Parameter(hidden = true) @Context SecurityContext sc,
                                                      @Parameter(description = "BSSID MAC address.") @PathParam("bssid") String bssid,
                                                      @Parameter(description = "SSID name.") @PathParam("ssid") String ssid,
                                                      @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                                      @Parameter(description = "Comma separated list of tap UUIDs to include. Use * for all taps the user can access. Without the parameter, no taps are selected and the result is empty.") @QueryParam("taps") String taps) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        return Response.ok(ActiveChannelListResponse.create(
                declaredChannels(nzyme.getDot11().findDeclaredChannelsOfSSID(bssid, ssid, timeRange, tapUuids)),
                tapFrequencies(nzyme.getDot11().getSSIDChannelUsageHistogram(bssid, ssid, timeRange, tapUuids))
        )).build();
    }

    @GET
    @Path("/bssids/show/{bssid}/ssids/show/{ssid}/frequencies/show/{frequency}/signal/waterfall")
    @Operation(operationId = "findDot11SsidSignalWaterfall", summary = "Get signal waterfall of an SSID",
            description = "Returns a signal strength heatmap of this SSID on one frequency, together with the signal "
                    + "tracks the track detector found, whether tracks were recorded at the same time, and the track "
                    + "detector configuration that was used. That is the configuration of the monitored network the "
                    + "BSSID is an expected BSSID of, or the default configuration. Exactly one tap must be selected because signal "
                    + "strength is only comparable within a single tap.",
            externalDocs = @ExternalDocumentation(description = "Signal tracks in the Nzyme documentation",
                    url = "https://go.nzyme.org/wifi-network-monitoring-signal-tracks"))
    @ApiResponse(responseCode = "200", description = "Waterfall data found.",
            content = @Content(schema = @Schema(implementation = SignalWaterfallResponse.class)))
    @ApiResponse(responseCode = "400", description = "Not exactly one tap was selected.", content = @Content)
    public Response ssidOfBSSIDSignalWaterfall(@Parameter(hidden = true) @Context SecurityContext sc,
                                               @Parameter(description = "BSSID MAC address.") @PathParam("bssid") String bssid,
                                               @Parameter(description = "SSID name.") @PathParam("ssid") String ssid,
                                               @Parameter(description = "Frequency in MHz.") @PathParam("frequency") int frequency,
                                               @Parameter(description = "Time range selector. Accepts the same format as the web interface time range picker.") @QueryParam("time_range") @Valid String timeRangeParameter,
                                               @Parameter(description = "UUID of exactly one tap to include.") @QueryParam("taps") String taps,
                                               @Parameter(description = "UUID of the monitored network to take the track detector configuration from, if the BSSID is an expected BSSID of several. Without it, or if it is not one of them, the oldest is used. Ignored for users who cannot manage WiFi monitoring.") @QueryParam("monitored_network") @Nullable UUID monitoredNetwork) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);
        List<UUID> tapUuids = parseAndValidateTapIds(authenticatedUser, nzyme, taps);
        TimeRange timeRange = parseTimeRangeQueryParameter(timeRangeParameter);

        if (tapUuids.size() != 1) {
            return Response.status(Response.Status.BAD_REQUEST).build();
        }

        // Access was checked above and count is 1.
        @SuppressWarnings("OptionalGetWithoutIsPresent")
        Tap tap = nzyme.getTapManager().findTap(tapUuids.get(0)).get();

        // Several monitored networks can expect the BSSID with this SSID. The oldest is used unless one is selected.
        List<MonitoredSSID> networks = nzyme.getDot11()
                .findMonitoredSSIDsOfBSSID(tap.organizationId(), tap.tenantId(), ssid, bssid);
        boolean networksVisible = userHasPermission(authenticatedUser, "dot11_monitoring_manage");
        Optional<MonitoredSSID> network = networks.stream()
                .filter(n -> networksVisible && n.uuid().equals(monitoredNetwork))
                .findFirst()
                .or(() -> networks.stream().findFirst());
        TrackDetectorConfig config = network.map(MonitoredSSID::signalTrackDetectorConfig)
                .orElse(TrackDetector.DEFAULT_CONFIG);

        TrackDetector.TrackDetectorHeatmapData heatmap = TrackDetector.toChartAxisMaps(
                nzyme.getDot11().getSSIDSignalStrengthWaterfall(bssid, ssid, frequency, timeRange, tap.uuid())
        );

        return Response.ok(SignalWaterfallResponse.create(
                heatmap,
                TrackDetector.detect(heatmap, config),
                SignalWaterfallConfigurationResponse.create(
                        config,
                        networksVisible ? network.map(MonitoredSSID::uuid).orElse(null) : null,
                        networksVisible
                                ? networks.stream().map(SignalWaterfallMonitoredNetworkResponse::create).toList()
                                : null
                )
        )).build();
    }

    @GET
    @Path("/ssids/names")
    @Operation(operationId = "findDot11SsidNames", summary = "List all recorded SSID names",
            description = "Returns the distinct names of all SSIDs that the taps of a tenant ever recorded. The list "
                    + "is empty if the user cannot access any tap of the tenant.")
    @ApiResponse(responseCode = "200", description = "SSID names found.",
            content = @Content(array = @ArraySchema(schema = @Schema(implementation = String.class))))
    @ApiResponse(responseCode = "404", description = "Organization or tenant not found, or not accessible by the calling user.", content = @Content)
    public Response allSSIDNames(@Parameter(hidden = true) @Context SecurityContext sc,
                                 @Parameter(description = "Organization UUID.") @QueryParam("organization_id") @NotNull UUID organizationId,
                                 @Parameter(description = "Tenant UUID.") @QueryParam("tenant_id") @NotNull UUID tenantId) {
        AuthenticatedUser authenticatedUser = getAuthenticatedUser(sc);

        if (!passedTenantDataAccessible(sc,  organizationId, tenantId)) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }


        List<UUID> tapUuids = parseAndValidateTapIdsDirect(
                authenticatedUser,
                nzyme,
                nzyme.getTapManager().allTapUUIDsAccessibleByScope(organizationId, tenantId)
        );

        return Response.ok(nzyme.getDot11().findAllSSIDNames(tapUuids)).build();
    }
    private static List<DeclaredChannelDetailsResponse> declaredChannels(List<DeclaredChannel> channels) {
        return channels.stream()
                .map(c -> DeclaredChannelDetailsResponse.create(
                        Dot11.frequencyToChannel(c.frequency()), c.frequency(), c.frames()
                ))
                .toList();
    }

    private static List<ActiveChannelDetailsResponse> tapFrequencies(List<ActiveChannel> frequencies) {
        return frequencies.stream()
                .map(c -> ActiveChannelDetailsResponse.create(
                        Dot11.frequencyToChannel(c.frequency()), c.frequency(), c.frames(), c.bytes()
                ))
                .toList();
    }

}
