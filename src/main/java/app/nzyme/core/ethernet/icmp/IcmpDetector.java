package app.nzyme.core.ethernet.icmp;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.detection.alerts.AlertOrigin;
import app.nzyme.core.detection.alerts.DetectionType;
import app.nzyme.core.ethernet.icmp.db.IcmpExclusionEntry;
import app.nzyme.core.ethernet.icmp.db.IcmpRedirectEntry;
import app.nzyme.core.ethernet.icmp.db.IcmpTracerouteEntry;
import app.nzyme.core.ethernet.icmp.db.IcmpTunnelEntry;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.taps.intake.DetectionReplay;
import app.nzyme.plugin.Subsystem;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.joda.time.DateTime;

import java.sql.Array;
import java.sql.SQLException;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public class IcmpDetector {

    private static final Logger LOG = LogManager.getLogger(IcmpDetector.class);

    private static final int MAXIMUM_REDIRECTED_DESTINATIONS = 100;
    private static final int MAXIMUM_ROUTERS = 64;

    // Classic UDP traceroute probes walk up from port 33434, one port per probe.
    private static final int TRACEROUTE_PORT_START = 33434;
    private static final int TRACEROUTE_PORT_END = 33534;

    // A run of distinct low TTL values from one source to one destination is a TCP traceroute even with no
    // router answering: no real TCP stack ramps a connection's TTL like that.
    private static final int TTL_RAMP_MINIMUM_DISTINCT = 3;
    private static final int TTL_RAMP_MAXIMUM_START = 2;
    private static final int TTL_RAMP_MAXIMUM_TTL = 64;

    // Every return of a tunnel or traceroute after a quiet detection window is a record of its own. Compared by
    // its addresses, the alert of the earlier records is re-opened and points to the latest one.
    private static final Set<String> COMPARED_BY_ADDRESSES = Set.of("source_address", "destination_address");

    private static final String DETECTOR_SAVEPOINT = "icmp_detector";
    private static final String CANDIDATE_SAVEPOINT = "icmp_candidate";

    private interface Step {
        void run() throws Exception;
    }

    private record TtlRamp(String sourceAddress, @Nullable String sourceMac, String destinationAddress,
                           long sessionCount, boolean destinationAnswered, Set<UUID> taps,
                           DateTime firstSeen, DateTime lastSeen) { }

    private final NzymeNode nzyme;
    private final ICMP icmp;

    public IcmpDetector(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.icmp = nzyme.getEthernet().icmp();
    }

    public void replayForTenant(UUID organizationId, UUID tenantId, DetectionReplay.Budget budget) {
        nzyme.getTablesService().backfills().replay().replayWindows(
                "icmp",
                organizationId,
                tenantId,
                () -> DetectionReplay.stepOf(icmp.getConfiguration(organizationId, tenantId).detectionWindowMinutes()),
                budget,
                moment -> runForTenant(organizationId, tenantId, moment)
        );
    }

    public void runForTenant(UUID organizationId, UUID tenantId) {
        runForTenant(organizationId, tenantId, null);
    }

    // Null is now. False if another node was running this detection for the tenant.
    public boolean runForTenant(UUID organizationId, UUID tenantId, @Nullable DateTime moment) {
        DateTime now = moment == null ? DateTime.now() : moment;

        IcmpConfiguration config = icmp.getConfiguration(organizationId, tenantId);

        if (moment == null) {
            icmp.retentionCleanDetections(organizationId, tenantId,
                    DateTime.now().minusDays(config.detectionRetentionTimeDays()));
        }

        if (!config.redirectDetectionEnabled() && !config.tracerouteDetectionEnabled() && !config.tunnelDetectionEnabled()) {
            return true;
        }

        List<UUID> taps = nzyme.getTapManager().findAllTapsOfTenant(organizationId, tenantId)
                .stream().map(Tap::uuid).collect(Collectors.toList());

        if (taps.isEmpty()) {
            return true;
        }

        DateTime until = now;
        DateTime since = until.minusMinutes(config.detectionWindowMinutes());

        return nzyme.getDatabase().inTransaction(handle -> {
            boolean locked = handle.createQuery("SELECT pg_try_advisory_xact_lock(hashtext(:key))")
                    .bind("key", "icmp_detection:" + organizationId + ":" + tenantId)
                    .mapTo(Boolean.class)
                    .one();

            if (!locked) {
                return false;
            }

            Map<IcmpExclusionEntry, IcmpExclusionMatcher> exclusions = icmp.exclusions()
                    .compileEnabled(handle, organizationId, tenantId);
            Map<Long, Long> exclusionMatches = new HashMap<>();

            if (config.redirectDetectionEnabled()) {
                isolated(handle, DETECTOR_SAVEPOINT,
                        () -> detectRedirects(handle, config, taps, since, until, organizationId, tenantId, exclusions, exclusionMatches),
                        e -> LOG.error("Could not run ICMP redirect detection for tenant [{}/{}].", organizationId, tenantId, e));
            }

            if (config.tracerouteDetectionEnabled()) {
                isolated(handle, DETECTOR_SAVEPOINT,
                        () -> detectTraceroutes(handle, config, taps, since, until, organizationId, tenantId, exclusions, exclusionMatches),
                        e -> LOG.error("Could not run ICMP traceroute detection for tenant [{}/{}].", organizationId, tenantId, e));
            }

            if (config.tunnelDetectionEnabled()) {
                isolated(handle, DETECTOR_SAVEPOINT,
                        () -> detectTunnels(handle, config, taps, since, until, organizationId, tenantId, exclusions, exclusionMatches),
                        e -> LOG.error("Could not run ICMP tunnel detection for tenant [{}/{}].", organizationId, tenantId, e));
            }

            isolated(handle, DETECTOR_SAVEPOINT, () -> {
                for (Map.Entry<Long, Long> match : exclusionMatches.entrySet()) {
                    icmp.exclusions().recordMatches(handle, match.getKey(), match.getValue());
                }
            }, e -> LOG.error("Could not record ICMP exclusion matches for tenant [{}/{}].", organizationId, tenantId, e));

            return true;
        });
    }

    // A failed statement aborts the transaction, and the commit at the end of the run then silently rolls back
    // everything the run wrote. The savepoint limits the loss to the step that failed.
    private void isolated(Handle handle, String savepoint, Step step, Consumer<Exception> onFailure) {
        handle.savepoint(savepoint);
        try {
            step.run();
            handle.releaseSavepoint(savepoint);
        } catch (Exception e) {
            onFailure.accept(e);
            handle.rollbackToSavepoint(savepoint);
        }
    }

    private void detectRedirects(Handle handle,
                                 IcmpConfiguration config,
                                 List<UUID> taps,
                                 DateTime since,
                                 DateTime until,
                                 UUID organizationId,
                                 UUID tenantId,
                                 Map<IcmpExclusionEntry, IcmpExclusionMatcher> exclusions,
                                 Map<Long, Long> exclusionMatches) {
        handle.createQuery("SELECT host(source_address) AS sender_address, " +
                        "mode() WITHIN GROUP (ORDER BY source_mac) AS sender_mac, " +
                        "host(redirect_gateway) AS gateway_address, host(destination_address) AS target_address, " +
                        "mode() WITHIN GROUP (ORDER BY destination_mac) AS target_mac, " +
                        "SUM(packet_count) AS packet_count, " +
                        "array_agg(DISTINCT host(quoted_destination_address)) AS redirected_destinations, " +
                        "array_agg(DISTINCT tap_uuid::text) AS taps, " +
                        "MIN(first_seen) AS first_seen, MAX(last_seen) AS last_seen, MAX(id) AS max_id " +
                        "FROM icmp_packets WHERE tap_uuid IN (<taps>) AND " + IcmpSql.redirect("") + " " +
                        "AND redirect_gateway IS NOT NULL AND last_seen >= :since AND last_seen <= :until " +
                        "GROUP BY source_address, redirect_gateway, destination_address")
                .bindList("taps", taps)
                .bind("since", since)
                .bind("until", until)
                .mapToMap()
                .forEach(row -> isolated(handle, CANDIDATE_SAVEPOINT, () -> {
                    String senderAddress = (String) row.get("sender_address");
                    String gatewayAddress = (String) row.get("gateway_address");
                    String targetAddress = (String) row.get("target_address");
                    String senderMac = (String) row.get("sender_mac");

                    IcmpExclusionEntry exclusion = icmp.exclusions().findMatching(exclusions,
                            IcmpDetectionType.REDIRECT, senderAddress, senderMac, gatewayAddress);
                    if (exclusion != null) {
                        exclusionMatches.merge(exclusion.id(), 1L, Long::sum);
                        return;
                    }
                    List<String> destinations = stringArray(row.get("redirected_destinations")).stream()
                            .filter(Objects::nonNull).limit(MAXIMUM_REDIRECTED_DESTINATIONS).toList();
                    Set<UUID> tapUuids = uuidArray(row.get("taps"));
                    long packetCount = ((Number) row.get("packet_count")).longValue();
                    DateTime firstSeen = new DateTime(row.get("first_seen"));
                    DateTime lastSeen = new DateTime(row.get("last_seen"));

                    Optional<IcmpRedirectEntry> existing = icmp.findRedirectByIdentity(
                            handle, organizationId, tenantId, senderAddress, gatewayAddress, targetAddress
                    );

                    if (existing.isPresent()) {
                        // Window overlaps previous runs: count only rows with last_seen after the stored last_seen.
                        long newPackets = countRedirectPacketsAfter(handle, taps, senderAddress, gatewayAddress,
                                targetAddress, existing.get().lastSeen(), until);
                        IcmpRedirectEntry updated = icmp.updateRedirect(handle, existing.get().id(), senderMac,
                                (String) row.get("target_mac"), destinations, newPackets, tapUuids, lastSeen);

                        if (config.alertOnRedirect() && AlertOrigin.seenElsewhere(existing.get().tapUuids(), tapUuids)) {
                            raiseRedirectAlert(updated, atNewLocations(tapUuids, existing.get().tapUuids()),
                                    organizationId, tenantId);
                        }
                        return;
                    }

                    IcmpRedirectEntry created = icmp.createRedirect(handle, organizationId, tenantId,
                            senderAddress, senderMac, gatewayAddress, targetAddress,
                            (String) row.get("target_mac"), destinations, packetCount, tapUuids, firstSeen, lastSeen);

                    if (config.alertOnRedirect()) {
                        raiseRedirectAlert(created, AlertOrigin.taps(tapUuids), organizationId, tenantId);
                    }
                }, e -> LOG.error("Could not process ICMP redirect candidate.", e)));
    }

    private long countRedirectPacketsAfter(Handle handle, List<UUID> taps, String sender, String gateway,
                                           String target, DateTime after, DateTime until) {
        return handle.createQuery("SELECT COALESCE(SUM(packet_count), 0) FROM icmp_packets WHERE tap_uuid IN (<taps>) " +
                        "AND " + IcmpSql.redirect("") + " AND source_address = :sender::inet AND redirect_gateway = :gateway::inet " +
                        "AND destination_address = :target::inet AND last_seen > :after AND last_seen <= :until")
                .bindList("taps", taps)
                .bind("sender", sender)
                .bind("gateway", gateway)
                .bind("target", target)
                .bind("after", after)
                .bind("until", until)
                .mapTo(Long.class)
                .one();
    }

    private void detectTraceroutes(Handle handle,
                                   IcmpConfiguration config,
                                   List<UUID> taps,
                                   DateTime since,
                                   DateTime until,
                                   UUID organizationId,
                                   UUID tenantId,
                                   Map<IcmpExclusionEntry, IcmpExclusionMatcher> exclusions,
                                   Map<Long, Long> exclusionMatches) {
        Map<String, TtlRamp> ramps = readTcpTtlRamps(handle, taps, since, until);
        Set<String> handled = Sets.newHashSet();

        handle.createQuery("SELECT host(destination_address) AS source_address, " +
                        "mode() WITHIN GROUP (ORDER BY destination_mac) AS source_mac, " +
                        "host(quoted_destination_address) AS traced_destination, " +
                        "mode() WITHIN GROUP (ORDER BY quoted_protocol) AS protocol, " +
                        "array_agg(DISTINCT host(source_address)) AS routers, " +
                        "SUM(packet_count) AS packet_count, " +
                        "array_agg(DISTINCT tap_uuid::text) AS taps, " +
                        "bool_or(quoted_protocol = 17 AND quoted_destination_port BETWEEN :port_start AND :port_end) AS udp_traceroute_ports, " +
                        "MIN(first_seen) AS first_seen, MAX(last_seen) AS last_seen " +
                        "FROM icmp_packets WHERE tap_uuid IN (<taps>) AND " + IcmpSql.timeExceeded("") + " " +
                        "AND quoted_destination_address IS NOT NULL AND last_seen >= :since AND last_seen <= :until " +
                        "GROUP BY destination_address, quoted_destination_address")
                .bindList("taps", taps)
                .bind("since", since)
                .bind("until", until)
                .bind("port_start", TRACEROUTE_PORT_START)
                .bind("port_end", TRACEROUTE_PORT_END)
                .mapToMap()
                .forEach(row -> isolated(handle, CANDIDATE_SAVEPOINT, () -> {
                    String sourceAddress = (String) row.get("source_address");
                    String destinationAddress = (String) row.get("traced_destination");
                    Integer protocol = row.get("protocol") == null ? null : ((Number) row.get("protocol")).intValue();
                    List<String> routers = stringArray(row.get("routers")).stream()
                            .filter(Objects::nonNull).limit(MAXIMUM_ROUTERS).toList();
                    Set<UUID> tapUuids = uuidArray(row.get("taps"));
                    long packetCount = ((Number) row.get("packet_count")).longValue();
                    DateTime firstSeen = new DateTime(row.get("first_seen"));
                    DateTime lastSeen = new DateTime(row.get("last_seen"));

                    String sourceMac = (String) row.get("source_mac");

                    IcmpExclusionEntry exclusion = icmp.exclusions().findMatching(exclusions,
                            IcmpDetectionType.TRACEROUTE, sourceAddress, sourceMac, null);
                    if (exclusion != null) {
                        exclusionMatches.merge(exclusion.id(), 1L, Long::sum);
                        return;
                    }

                    String pair = sourceAddress + "/" + destinationAddress;
                    TtlRamp ramp = ramps.get(pair);

                    // The destination itself answers the last probe with a port unreachable (UDP) or an echo reply.
                    boolean reached = destinationReached(handle, taps, sourceAddress, destinationAddress, since, until)
                            || (ramp != null && ramp.destinationAnswered());
                    boolean udpTraceroutePorts = Boolean.TRUE.equals(row.get("udp_traceroute_ports"));

                    // Accept a sub-threshold router count only when the trace is unmistakable anyway:
                    // reached, traceroute port range, or a TCP TTL ramp.
                    if (routers.size() < config.tracerouteMinimumRouters() && !reached && !udpTraceroutePorts && ramp == null) {
                        return;
                    }

                    handled.add(pair);
                    if (ramp != null) {
                        tapUuids.addAll(ramp.taps());
                        packetCount = Math.max(packetCount, ramp.sessionCount());
                    }

                    Optional<IcmpTracerouteEntry> existing = icmp.findActiveTraceroute(
                            handle, organizationId, tenantId, sourceAddress, destinationAddress, since, until
                    );

                    if (existing.isPresent()) {
                        Set<String> merged = new LinkedHashSet<>(existing.get().routers());
                        merged.addAll(routers);
                        icmp.updateTraceroute(handle, existing.get().id(), Lists.newArrayList(merged),
                                packetCount, reached, tapUuids, lastSeen);

                        if (config.alertOnTraceroute() && AlertOrigin.seenElsewhere(existing.get().tapUuids(), tapUuids)) {
                            raiseTracerouteAlert(existing.get(), atNewLocations(tapUuids, existing.get().tapUuids()),
                                    organizationId, tenantId);
                        }
                        return;
                    }

                    IcmpTracerouteEntry created = icmp.createTraceroute(handle, organizationId, tenantId,
                            sourceAddress, sourceMac, destinationAddress, protocol, routers,
                            packetCount, reached, tapUuids, firstSeen, lastSeen);

                    if (config.alertOnTraceroute()) {
                        raiseTracerouteAlert(created, AlertOrigin.taps(tapUuids), organizationId, tenantId);
                    }
                }, e -> LOG.error("Could not process ICMP traceroute candidate.", e)));

        // TCP traceroutes where no router answered at all, or only the time exceeded messages were out of view.
        for (Map.Entry<String, TtlRamp> entry : ramps.entrySet()) {
            if (handled.contains(entry.getKey())) {
                continue;
            }

            TtlRamp ramp = entry.getValue();
            isolated(handle, CANDIDATE_SAVEPOINT, () -> {
                IcmpExclusionEntry exclusion = icmp.exclusions().findMatching(exclusions,
                        IcmpDetectionType.TRACEROUTE, ramp.sourceAddress(), ramp.sourceMac(), null);
                if (exclusion != null) {
                    exclusionMatches.merge(exclusion.id(), 1L, Long::sum);
                    return;
                }

                Optional<IcmpTracerouteEntry> existing = icmp.findActiveTraceroute(
                        handle, organizationId, tenantId, ramp.sourceAddress(), ramp.destinationAddress(), since, until
                );

                if (existing.isPresent()) {
                    icmp.updateTraceroute(handle, existing.get().id(), existing.get().routers(), ramp.sessionCount(),
                            ramp.destinationAnswered(), ramp.taps(), ramp.lastSeen());

                    if (config.alertOnTraceroute() && AlertOrigin.seenElsewhere(existing.get().tapUuids(), ramp.taps())) {
                        raiseTracerouteAlert(existing.get(), atNewLocations(ramp.taps(), existing.get().tapUuids()),
                                organizationId, tenantId);
                    }
                    return;
                }

                IcmpTracerouteEntry created = icmp.createTraceroute(handle, organizationId, tenantId,
                        ramp.sourceAddress(), ramp.sourceMac(), ramp.destinationAddress(), 6, Collections.emptyList(),
                        ramp.sessionCount(), ramp.destinationAnswered(), ramp.taps(), ramp.firstSeen(), ramp.lastSeen());

                if (config.alertOnTraceroute()) {
                    raiseTracerouteAlert(created, AlertOrigin.taps(ramp.taps()), organizationId, tenantId);
                }
            }, e -> LOG.error("Could not process TCP traceroute candidate.", e));
        }
    }

    private Map<String, TtlRamp> readTcpTtlRamps(Handle handle, List<UUID> taps, DateTime since, DateTime until) {
        Map<String, TtlRamp> result = Maps.newHashMap();

        handle.createQuery("SELECT host(source_address) AS source_address, " +
                        "mode() WITHIN GROUP (ORDER BY source_mac) AS source_mac, " +
                        "host(destination_address) AS destination_address, COUNT(*) AS session_count, " +
                        "bool_or(state NOT IN ('SYNSENT', 'CLOSEDTIMEOUT', 'CLOSEDTIMEOUTNODE') OR bytes_rx_count > 0) AS answered, " +
                        "array_agg(DISTINCT tap_uuid::text) AS taps, " +
                        "MIN(start_time) AS first_seen, MAX(most_recent_segment_time) AS last_seen " +
                        "FROM l4_sessions WHERE tap_uuid IN (<taps>) AND l4_type = 'TCP' AND ip_ttl IS NOT NULL " +
                        "AND ip_ttl <= :maximum_ttl AND start_time >= :since AND start_time <= :until " +
                        "GROUP BY source_address, destination_address " +
                        "HAVING COUNT(DISTINCT ip_ttl) >= :minimum_distinct AND MIN(ip_ttl) <= :maximum_start")
                .bindList("taps", taps)
                .bind("since", since)
                .bind("until", until)
                .bind("maximum_ttl", TTL_RAMP_MAXIMUM_TTL)
                .bind("minimum_distinct", TTL_RAMP_MINIMUM_DISTINCT)
                .bind("maximum_start", TTL_RAMP_MAXIMUM_START)
                .mapToMap()
                .forEach(row -> {
                    try {
                        String source = (String) row.get("source_address");
                        String destination = (String) row.get("destination_address");
                        result.put(source + "/" + destination, new TtlRamp(
                                source,
                                (String) row.get("source_mac"),
                                destination,
                                ((Number) row.get("session_count")).longValue(),
                                Boolean.TRUE.equals(row.get("answered")),
                                uuidArray(row.get("taps")),
                                new DateTime(row.get("first_seen")),
                                new DateTime(row.get("last_seen"))
                        ));
                    } catch (Exception e) {
                        LOG.error("Could not read TCP TTL ramp candidate.", e);
                    }
                });

        return result;
    }

    private boolean destinationReached(Handle handle, List<UUID> taps, String source, String destination,
                                       DateTime since, DateTime until) {
        return handle.createQuery("SELECT COUNT(*) FROM icmp_packets WHERE tap_uuid IN (<taps>) " +
                        "AND source_address = :destination::inet AND destination_address = :source::inet " +
                        "AND (" + IcmpSql.portUnreachable("") + " OR " + IcmpSql.echoReply("") + ") " +
                        "AND last_seen >= :since AND last_seen <= :until")
                .bindList("taps", taps)
                .bind("source", source)
                .bind("destination", destination)
                .bind("since", since)
                .bind("until", until)
                .mapTo(Long.class)
                .one() > 0;
    }

    private static AlertOrigin atNewLocations(Collection<UUID> taps, Collection<UUID> alertedTaps) {
        return AlertOrigin.taps(taps).excludingLocationsOf(alertedTaps);
    }

    private void raiseRedirectAlert(IcmpRedirectEntry redirect, AlertOrigin origin, UUID organizationId, UUID tenantId) {
        Map<String, String> attributes = Maps.newHashMap();
        attributes.put("redirect_uuid", redirect.uuid().toString());
        attributes.put("sender_address", redirect.senderAddress());
        if (redirect.senderMac() != null) {
            attributes.put("sender_mac", redirect.senderMac());
        }
        attributes.put("gateway_address", redirect.gatewayAddress());
        attributes.put("target_address", redirect.targetAddress());
        attributes.put("packet_count", String.valueOf(redirect.packetCount()));

        raiseAlert(
                organizationId,
                tenantId,
                origin,
                DetectionType.ICMP_REDIRECT,
                "ICMP redirect from [" + redirect.senderAddress() + "] telling [" + redirect.targetAddress()
                        + "] to route via [" + redirect.gatewayAddress() + "] detected.",
                attributes,
                Set.of("sender_address", "gateway_address", "target_address")
        );
    }

    private void detectTunnels(Handle handle,
                               IcmpConfiguration config,
                               List<UUID> taps,
                               DateTime since,
                               DateTime until,
                               UUID organizationId,
                               UUID tenantId,
                               Map<IcmpExclusionEntry, IcmpExclusionMatcher> exclusions,
                               Map<Long, Long> exclusionMatches) {
        handle.createQuery("SELECT host(source_address) AS source_address, " +
                        "mode() WITHIN GROUP (ORDER BY source_mac) AS source_mac, " +
                        "host(destination_address) AS destination_address, " +
                        "mode() WITHIN GROUP (ORDER BY destination_mac) AS destination_mac, " +
                        "MAX(bytes_max) AS max_payload, SUM(packet_count) AS packet_count, " +
                        "array_agg(DISTINCT tap_uuid::text) AS taps, " +
                        "MIN(first_seen) AS first_seen, MAX(last_seen) AS last_seen " +
                        "FROM icmp_packets WHERE tap_uuid IN (<taps>) AND " + IcmpSql.echoRequest("") + " " +
                        "AND last_seen >= :since AND last_seen <= :until " +
                        "GROUP BY source_address, destination_address " +
                        "HAVING MAX(bytes_max) >= :min_payload AND SUM(packet_count) >= :min_packets")
                .bindList("taps", taps)
                .bind("since", since)
                .bind("until", until)
                .bind("min_payload", config.tunnelMinimumPayloadBytes())
                .bind("min_packets", config.tunnelMinimumPackets())
                .mapToMap()
                .forEach(row -> isolated(handle, CANDIDATE_SAVEPOINT, () -> {
                    String sourceAddress = (String) row.get("source_address");
                    String sourceMac = (String) row.get("source_mac");
                    String destinationAddress = (String) row.get("destination_address");
                    String destinationMac = (String) row.get("destination_mac");

                    IcmpExclusionEntry exclusion = icmp.exclusions().findMatching(exclusions,
                            IcmpDetectionType.TUNNEL, sourceAddress, sourceMac, null);
                    if (exclusion != null) {
                        exclusionMatches.merge(exclusion.id(), 1L, Long::sum);
                        return;
                    }

                    long maxPayload = ((Number) row.get("max_payload")).longValue();
                    long packetCount = ((Number) row.get("packet_count")).longValue();
                    Set<UUID> tapUuids = uuidArray(row.get("taps"));
                    DateTime firstSeen = new DateTime(row.get("first_seen"));
                    DateTime lastSeen = new DateTime(row.get("last_seen"));

                    Optional<IcmpTunnelEntry> existing = icmp.findActiveTunnel(
                            handle, organizationId, tenantId, sourceAddress, destinationAddress, since, until
                    );

                    if (existing.isPresent()) {
                        IcmpTunnelEntry updated = icmp.updateTunnel(handle, existing.get().id(), sourceMac,
                                destinationMac, maxPayload, packetCount, tapUuids, lastSeen);

                        if (config.alertOnTunnel() && AlertOrigin.seenElsewhere(existing.get().tapUuids(), tapUuids)) {
                            raiseTunnelAlert(updated, atNewLocations(tapUuids, existing.get().tapUuids()),
                                    organizationId, tenantId);
                        }
                        return;
                    }

                    IcmpTunnelEntry created = icmp.createTunnel(handle, organizationId, tenantId, sourceAddress,
                            sourceMac, destinationAddress, destinationMac, maxPayload, packetCount, tapUuids,
                            firstSeen, lastSeen);

                    if (config.alertOnTunnel()) {
                        raiseTunnelAlert(created, AlertOrigin.taps(tapUuids), organizationId, tenantId);
                    }
                }, e -> LOG.error("Could not process ICMP tunnel candidate.", e)));
    }

    // Alerts are written on connections of their own. A failure must not take back the finding they are about.
    private void raiseAlert(UUID organizationId,
                            UUID tenantId,
                            AlertOrigin origin,
                            DetectionType detectionType,
                            String details,
                            Map<String, String> attributes,
                            Set<String> comparisonAttributeKeys) {
        try {
            nzyme.getDetectionAlertService().raiseAlert(organizationId, tenantId, null, origin, detectionType,
                    Subsystem.ETHERNET, details, attributes, comparisonAttributeKeys);
        } catch (Exception e) {
            LOG.error("Could not raise alert of type [{}] for tenant [{}/{}].", detectionType, organizationId, tenantId, e);
        }
    }

    private void raiseTunnelAlert(IcmpTunnelEntry tunnel, AlertOrigin origin, UUID organizationId, UUID tenantId) {
        Map<String, String> attributes = Maps.newHashMap();
        attributes.put("tunnel_uuid", tunnel.uuid().toString());
        attributes.put("source_address", tunnel.sourceAddress());
        if (tunnel.sourceMac() != null) {
            attributes.put("source_mac", tunnel.sourceMac());
        }
        attributes.put("destination_address", tunnel.destinationAddress());
        attributes.put("max_payload_bytes", String.valueOf(tunnel.maxPayloadBytes()));

        raiseAlert(
                organizationId,
                tenantId,
                origin,
                DetectionType.ICMP_TUNNEL,
                "Possible ICMP tunnel from [" + tunnel.sourceAddress() + "] to [" + tunnel.destinationAddress()
                        + "] with echo payloads up to " + tunnel.maxPayloadBytes() + " bytes detected.",
                attributes,
                COMPARED_BY_ADDRESSES
        );
    }

    private void raiseTracerouteAlert(IcmpTracerouteEntry traceroute, AlertOrigin origin, UUID organizationId, UUID tenantId) {
        Map<String, String> attributes = Maps.newHashMap();
        attributes.put("traceroute_uuid", traceroute.uuid().toString());
        attributes.put("source_address", traceroute.sourceAddress());
        if (traceroute.sourceMac() != null) {
            attributes.put("source_mac", traceroute.sourceMac());
        }
        attributes.put("destination_address", traceroute.destinationAddress());
        attributes.put("router_count", String.valueOf(traceroute.routers().size()));

        raiseAlert(
                organizationId,
                tenantId,
                origin,
                DetectionType.ICMP_TRACEROUTE,
                "Traceroute from [" + traceroute.sourceAddress() + "] to [" + traceroute.destinationAddress()
                        + "] through " + traceroute.routers().size() + " routers detected.",
                attributes,
                COMPARED_BY_ADDRESSES
        );
    }

    private static List<String> stringArray(Object value) throws SQLException {
        List<String> result = Lists.newArrayList();
        if (value == null) {
            return result;
        }

        for (Object o : (Object[]) ((Array) value).getArray()) {
            result.add(o == null ? null : o.toString());
        }

        return result;
    }

    private static Set<UUID> uuidArray(Object value) throws SQLException {
        Set<UUID> result = Sets.newHashSet();
        for (String s : stringArray(value)) {
            if (s != null) {
                result.add(UUID.fromString(s));
            }
        }

        return result;
    }

}
