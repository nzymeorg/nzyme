package app.nzyme.core.ethernet.beacons;

import app.nzyme.core.ethernet.InternalAddresses;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.detection.alerts.AlertOrigin;
import app.nzyme.core.detection.alerts.DetectionType;
import app.nzyme.core.ethernet.beacons.db.BeaconEntry;
import app.nzyme.core.ethernet.beacons.db.BeaconExclusionEntry;
import app.nzyme.core.ethernet.beacons.db.BeaconSourceEntry;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.taps.intake.DetectionReplay;
import app.nzyme.core.util.MetricNames;
import app.nzyme.core.util.Tools;
import com.codahale.metrics.Timer;
import app.nzyme.plugin.Subsystem;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.joda.time.DateTime;
import org.joda.time.Duration;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.sql.Array;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class BeaconDetector {

    private static final String REPLAY_NAME = "beacons";

    private static final Logger LOG = LogManager.getLogger(BeaconDetector.class);

    private static final List<String> EXCLUDED_L4_TAGS = List.of(
            "TLS", "SOCKS", "DNS", "NTP", "STUN", "TURN", "DHCP4", "DHCP6", "RTP", "WebRTC", "DTLS", "WireGuard", "OpenVPN", "DERP", "Teredo"
    );

    private static final Duration MAXIMUM_COLLAPSE_WINDOW = Duration.standardSeconds(5);

    private static final Duration ACTIVITY_MARGIN = Duration.standardMinutes(5);

    private static final int DETAIL_CHUNK_SIZE = 100;

    private final NzymeNode nzyme;
    private final Beacons beacons;
    private final ObjectMapper om;

    private final Timer runTimer;
    private final Timer candidateDiscoveryTimer;

    private final Map<String, DateTime> lastRuns = Maps.newConcurrentMap();

    public BeaconDetector(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.beacons = nzyme.getEthernet().beacons();
        this.om = new ObjectMapper();
        this.runTimer = nzyme.getMetrics().timer(MetricNames.BEACON_DETECTION_RUN_TIMER);
        this.candidateDiscoveryTimer = nzyme.getMetrics().timer(MetricNames.BEACON_CANDIDATE_DISCOVERY_TIMER);
    }

    private enum DetailSource { L4, TLS, SOCKS, DNS }

    private static class Candidate {
        final BeaconType type;
        final String destinationKey;
        @Nullable final String destinationHost;
        @Nullable final String destinationAddress;
        @Nullable final Integer destinationPort;
        final boolean siteLocal;
        final String sourceAddress;
        @Nullable final String sourceMac;
        final String groupHost;
        @Nullable final Integer groupPort;
        @Nullable final String l4Type;
        final List<DateTime> timestamps;
        final Map<String, Object> enrichment;

        Candidate(BeaconType type, String destinationKey, @Nullable String destinationHost,
                  @Nullable String destinationAddress, @Nullable Integer destinationPort, boolean siteLocal,
                  String sourceAddress, @Nullable String sourceMac, String groupHost, @Nullable Integer groupPort,
                  @Nullable String l4Type, List<DateTime> timestamps, Map<String, Object> enrichment) {
            this.type = type;
            this.destinationKey = destinationKey;
            this.destinationHost = destinationHost;
            this.destinationAddress = destinationAddress;
            this.destinationPort = destinationPort;
            this.siteLocal = siteLocal;
            this.sourceAddress = sourceAddress;
            this.sourceMac = sourceMac;
            this.groupHost = groupHost;
            this.groupPort = groupPort;
            this.l4Type = l4Type;
            this.timestamps = timestamps;
            this.enrichment = enrichment;
        }

        DetailSource detailSource() {
            switch (type) {
                case TLS: return DetailSource.TLS;
                case SOCKS: return DetailSource.SOCKS;
                case DNS: return DetailSource.DNS;
                default: return DetailSource.L4;
            }
        }
    }

    private record Detail(DateTime timestamp,
                          @Nullable String destinationAddress,
                          @Nullable String destinationMac,
                          @Nullable String tapUuid,
                          @Nullable String sessionKey,
                          @Nullable Long bytesRx,
                          @Nullable Long bytesTx,
                          @Nullable Long bytesTotal) { }

    private record Pending(Candidate candidate,
                           long beaconId,
                           long sourceId,
                           IntervalAnalysis.Result analysis,
                           DateTime detailSince) { }

    private record NewAlert(Pending pending, BeaconEntry beacon, BeaconSourceEntry source, boolean newBeacon) { }

    public void runForTenant(UUID organizationId, UUID tenantId) {
        BeaconsConfiguration config = beacons.getConfiguration(organizationId, tenantId);

        beacons.retentionCleanCheckins(
                organizationId, tenantId, DateTime.now().minusDays(config.checkinRetentionTimeDays())
        );

        if (!config.detectionEnabled() || config.enabledSources().isEmpty()) {
            LOG.debug("Beacon detection disabled for tenant [{}/{}]. Skipping.", organizationId, tenantId);
            return;
        }

        List<UUID> taps = nzyme.getTapManager().findAllTapsOfTenant(organizationId, tenantId)
                .stream().map(Tap::uuid).collect(Collectors.toList());

        if (taps.isEmpty()) {
            LOG.debug("Tenant [{}/{}] has no taps. Skipping beacon detection.", organizationId, tenantId);
            return;
        }

        DateTime until = DateTime.now();
        DateTime since = until.minusMinutes(config.detectionWindowMinutes());

        String runKey = organizationId + "/" + tenantId;
        DateTime lastRun = lastRuns.get(runKey);
        DateTime activitySince = lastRun == null ? since : later(since, lastRun.minus(ACTIVITY_MARGIN));

        try (Timer.Context ignored = runTimer.time()) {
            if (runDetection(config, taps, since, activitySince, until, organizationId, tenantId)) {
                lastRuns.put(runKey, until);
            }
        }
    }

    /*
     * A run only looks at pairs that were active since the run before it. What a tap delivered late was active
     * before that. This run looks at every pair that was active since the late data began, over the same time a run
     * over current data looks at. Late data from before that time is not searched for beacons.
     */
    public void replayForTenant(UUID organizationId, UUID tenantId, DetectionReplay.Budget budget) {
        DetectionReplay replay = nzyme.getTablesService().backfills().replay();

        List<DetectionReplay.Span> spans = replay.pending(REPLAY_NAME, organizationId, tenantId);
        if (spans.isEmpty() || budget.isUsedUp()) {
            return;
        }

        BeaconsConfiguration config = beacons.getConfiguration(organizationId, tenantId);
        List<UUID> taps = nzyme.getTapManager().findAllTapsOfTenant(organizationId, tenantId)
                .stream().map(Tap::uuid).collect(Collectors.toList());

        if (!config.detectionEnabled() || config.enabledSources().isEmpty() || taps.isEmpty()) {
            replay.skip(REPLAY_NAME, organizationId, tenantId);
            return;
        }

        DateTime until = DateTime.now();
        DateTime since = until.minusMinutes(config.detectionWindowMinutes());

        DateTime activitySince = until;
        for (DetectionReplay.Span span : spans) {
            activitySince = span.from().isBefore(activitySince) ? span.from() : activitySince;
        }

        if (!runDetection(config, taps, since, later(since, activitySince.minus(ACTIVITY_MARGIN)), until, organizationId, tenantId)) {
            return;
        }

        for (DetectionReplay.Span span : spans) {
            if (span.delivered()) {
                replay.finish(REPLAY_NAME, span.backfillId(), span.until());
            } else if (span.evaluableUntil().isAfter(span.from())) {
                replay.advance(REPLAY_NAME, span.backfillId(), span.evaluableUntil());
            }
        }
    }

    private boolean runDetection(BeaconsConfiguration config,
                                 List<UUID> taps,
                                 DateTime since,
                                 DateTime activitySince,
                                 DateTime until,
                                 UUID organizationId,
                                 UUID tenantId) {
        InternalAddresses.Rules internalAddresses = nzyme.getEthernet().internalAddresses().of(organizationId, tenantId);

        return nzyme.getDatabase().inTransaction(handle -> {
            /*
             * All nodes of a cluster run this detector. The advisory lock makes sure that only one node processes
             * a tenant at a time. Another node that finds the lock taken simply skips this run.
             */
            boolean locked = handle.createQuery("SELECT pg_try_advisory_xact_lock(hashtext(:key))")
                    .bind("key", "beacon_detection:" + organizationId + ":" + tenantId)
                    .mapTo(Boolean.class)
                    .one();

            if (!locked) {
                LOG.debug("Beacon detection for tenant [{}/{}] is running on another node. Skipping.",
                        organizationId, tenantId);
                return false;
            }

            List<Candidate> candidates = Lists.newArrayList();

            try (Timer.Context ignored = candidateDiscoveryTimer.time()) {
                if (config.enabledSources().contains(BeaconType.TLS)) {
                    readSource(handle, "TLS", candidates,
                            () -> readTlsCandidates(handle, taps, since, activitySince, until, config, internalAddresses));
                }

                if (config.enabledSources().contains(BeaconType.SOCKS)) {
                    readSource(handle, "SOCKS", candidates,
                            () -> readSocksCandidates(handle, taps, since, activitySince, until, config, internalAddresses));
                }

                if (config.enabledSources().contains(BeaconType.DNS)) {
                    readSource(handle, "DNS", candidates,
                            () -> readDnsCandidates(handle, taps, since, activitySince, until, config));
                }

                if (config.enabledSources().contains(BeaconType.TCP) || config.enabledSources().contains(BeaconType.UDP)
                        || config.enabledSources().contains(BeaconType.HTTP)
                        || config.enabledSources().contains(BeaconType.SSH)) {
                    readSource(handle, "L4", candidates,
                            () -> readL4Candidates(handle, taps, since, activitySince, until, config));
                }
            }

            LOG.debug("Analyzing [{}] beacon candidates of tenant [{}/{}].",
                    candidates.size(), organizationId, tenantId);

            processCandidates(handle, candidates, config, taps, since, until, organizationId, tenantId);

            return true;
        });
    }

    private void readSource(Handle handle, String name, List<Candidate> target, Supplier<List<Candidate>> reader) {
        String savepoint = "beacon_source_" + name.toLowerCase();
        handle.savepoint(savepoint);
        try {
            target.addAll(reader.get());
            handle.release(savepoint);
        } catch (Exception e) {
            LOG.error("Could not read [{}] beacon candidates. Skipping this data source.", name, e);
            handle.rollbackToSavepoint(savepoint);
        }
    }

    private void processCandidates(Handle handle,
                                   List<Candidate> candidates,
                                   BeaconsConfiguration config,
                                   List<UUID> taps,
                                   DateTime since,
                                   DateTime until,
                                   UUID organizationId,
                                   UUID tenantId) {
        Map<String, BeaconEntry> knownBeacons = Maps.newHashMap();
        for (BeaconEntry beacon : beacons.findAllBeaconsOfTenant(handle, organizationId, tenantId)) {
            knownBeacons.put(beacon.destinationKey(), beacon);
        }

        Map<String, BeaconSourceEntry> knownSources = Maps.newHashMap();
        for (BeaconSourceEntry source : beacons.findAllSourcesOfBeacons(handle,
                knownBeacons.values().stream().map(BeaconEntry::id).collect(Collectors.toList()))) {
            knownSources.put(sourceKey(source.beaconId(), source.sourceAddress(), source.sourceMac()), source);
        }

        double tolerance = config.maximumJitterPercent() / 100.0;
        double minimumRegularity = config.minimumRegularityPercent() / 100.0;

        Map<BeaconExclusionEntry, BeaconExclusionMatcher> exclusions = beacons.exclusions()
                .compileEnabled(handle, organizationId, tenantId);
        Map<Long, Long> exclusionMatches = Maps.newHashMap();

        Map<Long, Candidate> touchedBeacons = Maps.newHashMap();
        Set<Long> beaconsWithNewCheckins = new HashSet<>();
        Map<DetailSource, List<Pending>> pending = new EnumMap<>(DetailSource.class);

        // Only the connections of a check-in say which taps saw it, so alerts wait until those are read.
        List<NewAlert> newAlerts = Lists.newArrayList();
        Map<Pending, Set<UUID>> tapsOfPending = new IdentityHashMap<>();
        Map<Long, Set<UUID>> tapsOfBeacon = Maps.newHashMap();

        for (Candidate candidate : candidates) {
            try {
                if (!config.enabledSources().contains(candidate.type)) {
                    continue;
                }

                if (candidate.siteLocal && !config.includeSiteLocalDestinations()) {
                    continue;
                }

                if (isMulticast(candidate.destinationAddress)) {
                    continue;
                }

                BeaconExclusionEntry exclusion = findMatchingExclusion(exclusions, candidate);
                if (exclusion != null) {
                    exclusionMatches.merge(exclusion.id(), 1L, Long::sum);
                    continue;
                }

                int minimumInterval = candidate.type == BeaconType.DNS
                        ? config.dnsMinimumIntervalSeconds() : config.minimumIntervalSeconds();

                Duration collapseWindow = Duration.millis(Math.min(
                        MAXIMUM_COLLAPSE_WINDOW.getMillis(), (minimumInterval * 1000L) / 2
                ));

                IntervalAnalysis.Result analysis = IntervalAnalysis.analyze(
                        candidate.timestamps, collapseWindow, tolerance
                );

                boolean isBeacon = IntervalAnalysis.isBeacon(
                        analysis, config.minimumCheckins(), minimumInterval, minimumRegularity
                );

                BeaconEntry beacon = knownBeacons.get(candidate.destinationKey);

                if (beacon != null && isMoreSpecificType(candidate.type, beacon.type())) {
                    // A generic TCP/UDP beacon turned out to carry a known protocol. Upgrade its type.
                    beacons.updateBeaconType(handle, beacon.id(), candidate.type);
                    beacon = beacons.findBeaconById(handle, beacon.id()).orElse(beacon);
                    knownBeacons.put(beacon.destinationKey(), beacon);
                }

                BeaconSourceEntry source = beacon == null ? null
                        : knownSources.get(sourceKey(beacon.id(), candidate.sourceAddress, candidate.sourceMac));

                boolean newBeacon = false;
                boolean newSource = false;
                DateTime detailSince = since;

                if (source == null) {
                    // Unknown source. Only becomes part of a beacon if it is actually beaconing.
                    if (!isBeacon) {
                        continue;
                    }

                    if (beacon == null) {
                        beacon = beacons.createBeacon(
                                handle,
                                organizationId,
                                tenantId,
                                candidate.type,
                                candidate.destinationKey,
                                candidate.destinationHost,
                                candidate.destinationAddress,
                                candidate.destinationPort,
                                candidate.siteLocal,
                                serializeEnrichment(candidate.enrichment),
                                analysis.firstSeen(),
                                analysis.lastSeen()
                        );
                        knownBeacons.put(beacon.destinationKey(), beacon);
                        newBeacon = true;
                    }

                    source = beacons.createSource(
                            handle, beacon.id(), candidate.sourceAddress, candidate.sourceMac, analysis
                    );
                    knownSources.put(sourceKey(beacon.id(), source.sourceAddress(), source.sourceMac()), source);
                    newSource = true;
                } else {
                    detailSince = later(since, source.lastSeen().minus(MAXIMUM_COLLAPSE_WINDOW));
                }

                Pending p = new Pending(candidate, beacon.id(), source.id(), analysis, detailSince);
                pending.computeIfAbsent(candidate.detailSource(), k -> Lists.newArrayList()).add(p);
                touchedBeacons.put(beacon.id(), candidate);

                if (newBeacon && config.alertOnNewBeacon()) {
                    newAlerts.add(new NewAlert(p, beacon, source, true));
                } else if (newSource && config.alertOnNewSource()) {
                    newAlerts.add(new NewAlert(p, beacon, source, false));
                }
            } catch (Exception e) {
                LOG.error("Could not process beacon candidate [{}/{}] of tenant [{}/{}]. Skipping.",
                        candidate.type, candidate.destinationKey, organizationId, tenantId, e);
            }
        }

        for (Map.Entry<DetailSource, List<Pending>> entry : pending.entrySet()) {
            for (List<Pending> chunk : Lists.partition(entry.getValue(), DETAIL_CHUNK_SIZE)) {
                String savepoint = "beacon_details_" + entry.getKey().name().toLowerCase();
                handle.savepoint(savepoint);
                try {
                    Map<Integer, List<Detail>> details = readDetails(handle, entry.getKey(), chunk, taps, until);
                    for (int i = 0; i < chunk.size(); i++) {
                        Pending p = chunk.get(i);
                        Set<UUID> seenBy = tapsOf(details.getOrDefault(i, List.of()));
                        tapsOfPending.put(p, seenBy);
                        tapsOfBeacon.computeIfAbsent(p.beaconId(), k -> Sets.newLinkedHashSet()).addAll(seenBy);

                        int newCheckins = recordCheckins(handle, p, details.getOrDefault(i, List.of()));
                        beacons.updateSourceStatistics(handle, p.sourceId(), p.analysis(), newCheckins);
                        if (newCheckins > 0) {
                            beaconsWithNewCheckins.add(p.beaconId());
                        }
                    }
                    handle.release(savepoint);
                } catch (Exception e) {
                    LOG.error("Could not record [{}] beacon check-ins of tenant [{}/{}]. Skipping.",
                            entry.getKey(), organizationId, tenantId, e);
                    handle.rollbackToSavepoint(savepoint);
                }
            }
        }

        for (NewAlert alert : newAlerts) {
            try {
                AlertOrigin origin = AlertOrigin.taps(tapsOfPending.getOrDefault(alert.pending(), Set.of()));
                if (alert.newBeacon()) {
                    raiseNewBeaconAlert(alert.beacon(), alert.pending().candidate(), origin, organizationId, tenantId);
                } else {
                    raiseNewSourceAlert(alert.beacon(), alert.source(), origin, organizationId, tenantId);
                }
            } catch (Exception e) {
                LOG.error("Could not raise alert for beacon [{}] of tenant [{}/{}].",
                        alert.beacon().uuid(), organizationId, tenantId, e);
            }
        }

        for (Map.Entry<Long, Long> match : exclusionMatches.entrySet()) {
            beacons.exclusions().recordMatches(handle, match.getKey(), match.getValue());
        }

        // Refresh aggregates and raise activity alerts for all beacons that were touched in this run.
        for (Map.Entry<Long, Candidate> touched : touchedBeacons.entrySet()) {
            Candidate candidate = touched.getValue();
            beacons.refreshBeaconAggregates(
                    handle,
                    touched.getKey(),
                    candidate.destinationAddress,
                    serializeEnrichment(candidate.enrichment)
            );

            if (!beaconsWithNewCheckins.contains(touched.getKey())) {
                continue;
            }

            Optional<BeaconEntry> refreshed = beacons.findBeaconById(handle, touched.getKey());
            if (refreshed.isEmpty()) {
                continue;
            }

            BeaconClassification classification;
            try {
                classification = BeaconClassification.valueOf(refreshed.get().classification());
            } catch (IllegalArgumentException e) {
                LOG.error("Unknown classification [{}] of beacon [{}].",
                        refreshed.get().classification(), refreshed.get().uuid());
                continue;
            }

            AlertOrigin origin = AlertOrigin.taps(tapsOfBeacon.getOrDefault(touched.getKey(), Set.of()));
            if (classification == BeaconClassification.SUSPICIOUS && config.alertOnSuspiciousActivity()) {
                raiseActivityAlert(refreshed.get(), DetectionType.BEACON_ACTIVITY_SUSPICIOUS, origin, organizationId, tenantId);
            } else if (classification == BeaconClassification.MALICIOUS && config.alertOnMaliciousActivity()) {
                raiseActivityAlert(refreshed.get(), DetectionType.BEACON_ACTIVITY_MALICIOUS, origin, organizationId, tenantId);
            }
        }
    }

    @Nullable
    private static BeaconExclusionEntry findMatchingExclusion(Map<BeaconExclusionEntry, BeaconExclusionMatcher> exclusions,
                                                              Candidate candidate) {
        for (Map.Entry<BeaconExclusionEntry, BeaconExclusionMatcher> e : exclusions.entrySet()) {
            if (e.getValue().matches(candidate.type.name(), candidate.destinationHost, candidate.destinationAddress,
                    candidate.destinationPort, candidate.sourceAddress, candidate.sourceMac)) {
                return e.getKey();
            }
        }

        return null;
    }

    private static Set<UUID> tapsOf(List<Detail> details) {
        Set<UUID> taps = Sets.newLinkedHashSet();
        for (Detail detail : details) {
            if (detail.tapUuid() != null) {
                taps.add(UUID.fromString(detail.tapUuid()));
            }
        }

        return taps;
    }

    private int recordCheckins(Handle handle, Pending pending, List<Detail> details) {
        List<DateTime> checkins = pending.analysis().checkins().stream()
                .filter(c -> !c.isBefore(pending.detailSince()))
                .collect(Collectors.toList());
        if (checkins.isEmpty()) {
            return 0;
        }

        List<BeaconCheckinRecord> records = Lists.newArrayList();
        for (DateTime checkin : checkins) {
            records.add(new BeaconCheckinRecord(checkin, pending.candidate().l4Type));
        }

        int j = 0;
        for (Detail detail : details) {
            if (detail.timestamp().isBefore(checkins.get(0))) {
                continue;
            }

            while (j + 1 < checkins.size() && !checkins.get(j + 1).isAfter(detail.timestamp())) {
                j++;
            }

            records.get(j).addConnection(
                    detail.destinationAddress(),
                    detail.destinationMac(),
                    detail.tapUuid(),
                    detail.sessionKey(),
                    detail.bytesRx(),
                    detail.bytesTx(),
                    detail.bytesTotal()
            );
        }

        return beacons.insertCheckins(handle, pending.beaconId(), pending.sourceId(), records);
    }

    private static DateTime later(DateTime a, DateTime b) {
        return a.isAfter(b) ? a : b;
    }

    private static DateTime earlier(DateTime a, DateTime b) {
        return a.isBefore(b) ? a : b;
    }

    private static String l4TagCondition(String alias) {
        return "AND NOT jsonb_exists_any(COALESCE(" + alias + "tags, '[]'::jsonb), string_to_array(:excluded_tags, ',')) ";
    }

    private List<Candidate> readL4Candidates(Handle handle,
                                             List<UUID> taps,
                                             DateTime since,
                                             DateTime activitySince,
                                             DateTime until,
                                             BeaconsConfiguration config) {
        // Multicast destinations (mDNS, SSDP, etc) are periodic by nature and never a beacon.
        String siteLocalCondition = "AND destination_address_is_multicast = false " +
                (config.includeSiteLocalDestinations()
                        ? "" : "AND destination_address_is_site_local = false AND destination_address_is_loopback = false ");

        List<Candidate> result = Lists.newArrayList();
        handle.createQuery("WITH active AS (SELECT DISTINCT l4_type, source_address, source_mac, destination_address, " +
                        "destination_port FROM l4_sessions WHERE tap_uuid IN (<taps>) AND start_time >= :activity_since " +
                        "AND start_time <= :until " + siteLocalCondition + l4TagCondition("") + ") " +
                        "SELECT s.l4_type, host(s.source_address) AS source_address, s.source_mac, " +
                        "host(s.destination_address) AS destination_address, s.destination_port, " +
                        "bool_or(s.destination_address_is_site_local) AS site_local, " +
                        "bool_or(jsonb_exists(COALESCE(s.tags, '[]'::jsonb), 'HTTP')) AS has_http, " +
                        "bool_or(jsonb_exists(COALESCE(s.tags, '[]'::jsonb), 'SSH')) AS has_ssh, " +
                        "(array_agg(s.fingerprint ORDER BY s.start_time DESC))[1] AS fingerprint, " +
                        "array_agg(s.start_time ORDER BY s.start_time) AS timestamps " +
                        "FROM l4_sessions s JOIN active a ON a.l4_type = s.l4_type " +
                        "AND a.source_address = s.source_address AND a.source_mac IS NOT DISTINCT FROM s.source_mac " +
                        "AND a.destination_address = s.destination_address AND a.destination_port = s.destination_port " +
                        "WHERE s.tap_uuid IN (<taps>) AND s.start_time >= :since AND s.start_time <= :until " +
                        l4TagCondition("s.") +
                        "GROUP BY s.l4_type, s.source_address, s.source_mac, s.destination_address, s.destination_port " +
                        "HAVING COUNT(*) >= :minimum_checkins")
                .bindList("taps", taps)
                .bind("since", since)
                .bind("activity_since", activitySince)
                .bind("until", until)
                .bind("excluded_tags", String.join(",", EXCLUDED_L4_TAGS))
                .bind("minimum_checkins", config.minimumCheckins())
                .mapToMap()
                .forEach(row -> {
                    try {
                        BeaconType type;
                        if (Boolean.TRUE.equals(row.get("has_ssh"))) {
                            type = BeaconType.SSH;
                        } else if (Boolean.TRUE.equals(row.get("has_http"))) {
                            type = BeaconType.HTTP;
                        } else if ("UDP".equals(row.get("l4_type"))) {
                            type = BeaconType.UDP;
                        } else {
                            type = BeaconType.TCP;
                        }

                        String destinationAddress = (String) row.get("destination_address");
                        int destinationPort = (Integer) row.get("destination_port");

                        Map<String, Object> enrichment = Maps.newHashMap();
                        enrichment.put("l4_type", row.get("l4_type"));
                        if (row.get("fingerprint") != null) {
                            enrichment.put("fingerprint", row.get("fingerprint"));
                        }

                        result.add(new Candidate(
                                type,
                                "ip:" + destinationAddress + ":" + destinationPort,
                                null,
                                destinationAddress,
                                destinationPort,
                                Boolean.TRUE.equals(row.get("site_local")),
                                (String) row.get("source_address"),
                                (String) row.get("source_mac"),
                                destinationAddress,
                                destinationPort,
                                (String) row.get("l4_type"),
                                timestampArray(row.get("timestamps")),
                                enrichment
                        ));
                    } catch (Exception e) {
                        LOG.error("Could not read L4 beacon candidate.", e);
                    }
                });

        return result;
    }

    private List<Candidate> readTlsCandidates(Handle handle,
                                              List<UUID> taps,
                                              DateTime since,
                                              DateTime activitySince,
                                              DateTime until,
                                              BeaconsConfiguration config,
                                              InternalAddresses.Rules internalAddresses) {
        List<Candidate> result = Lists.newArrayList();
        handle.createQuery("WITH active AS (SELECT DISTINCT source_address, source_mac, " +
                        "COALESCE(server_name, host(destination_address)) AS destination_host, destination_port " +
                        "FROM tls_sessions WHERE tap_uuid IN (<taps>) AND established_at >= :activity_since " +
                        "AND established_at <= :until) " +
                        "SELECT host(t.source_address) AS source_address, t.source_mac, " +
                        "COALESCE(t.server_name, host(t.destination_address)) AS destination_host, t.destination_port, " +
                        "bool_or(t.server_name IS NOT NULL) AS has_server_name, " +
                        "(array_agg(host(t.destination_address) ORDER BY t.established_at DESC))[1] AS destination_address, " +
                        "(array_agg(t.ja4 ORDER BY t.established_at DESC))[1] AS ja4, " +
                        "(array_agg(t.version ORDER BY t.established_at DESC))[1] AS version, " +
                        "(array_agg(t.alpn_selected ORDER BY t.established_at DESC))[1] AS alpn_selected, " +
                        "(array_agg(encode(t.server_leaf_sha256, 'hex') ORDER BY t.established_at DESC))[1] AS server_leaf_sha256, " +
                        "(array_agg(cert.common_name ORDER BY t.established_at DESC))[1] AS server_leaf_common_name, " +
                        "(array_agg(cert.issuer ORDER BY t.established_at DESC))[1] AS server_leaf_issuer, " +
                        "(array_agg(t.server_leaf_self_signed ORDER BY t.established_at DESC))[1] AS server_leaf_self_signed, " +
                        "(array_agg(t.chain_trusted ORDER BY t.established_at DESC))[1] AS chain_trusted, " +
                        "(array_agg(t.sni_matches_certificate ORDER BY t.established_at DESC))[1] AS sni_matches_certificate, " +
                        "array_agg(DISTINCT host(t.destination_address)) AS destination_addresses, " +
                        "array_agg(t.established_at ORDER BY t.established_at) AS timestamps " +
                        "FROM tls_sessions t JOIN active a ON a.source_address = t.source_address " +
                        "AND a.source_mac IS NOT DISTINCT FROM t.source_mac " +
                        "AND a.destination_host = COALESCE(t.server_name, host(t.destination_address)) " +
                        "AND a.destination_port = t.destination_port " +
                        "LEFT JOIN certificates cert ON cert.sha256 = t.server_leaf_sha256 " +
                        "WHERE t.tap_uuid IN (<taps>) AND t.established_at >= :since AND t.established_at <= :until " +
                        "GROUP BY t.source_address, t.source_mac, COALESCE(t.server_name, host(t.destination_address)), t.destination_port " +
                        "HAVING COUNT(*) >= :minimum_checkins")
                .bindList("taps", taps)
                .bind("since", since)
                .bind("activity_since", activitySince)
                .bind("until", until)
                .bind("minimum_checkins", config.minimumCheckins())
                .mapToMap()
                .forEach(row -> {
                    try {
                        boolean hasServerName = Boolean.TRUE.equals(row.get("has_server_name"));
                        String destinationHost = (String) row.get("destination_host");
                        String destinationAddress = (String) row.get("destination_address");
                        int destinationPort = (Integer) row.get("destination_port");

                        Map<String, Object> enrichment = Maps.newHashMap();
                        putIfNotNull(enrichment, "server_name", hasServerName ? destinationHost : null);
                        putIfNotNull(enrichment, "ja4", row.get("ja4"));
                        putIfNotNull(enrichment, "version", row.get("version"));
                        putIfNotNull(enrichment, "alpn_selected", row.get("alpn_selected"));
                        putIfNotNull(enrichment, "server_leaf_sha256", row.get("server_leaf_sha256"));
                        putIfNotNull(enrichment, "server_leaf_common_name", row.get("server_leaf_common_name"));
                        putIfNotNull(enrichment, "server_leaf_issuer", row.get("server_leaf_issuer"));
                        putIfNotNull(enrichment, "server_leaf_self_signed", row.get("server_leaf_self_signed"));
                        putIfNotNull(enrichment, "chain_trusted", row.get("chain_trusted"));
                        putIfNotNull(enrichment, "sni_matches_certificate", row.get("sni_matches_certificate"));

                        result.add(new Candidate(
                                BeaconType.TLS,
                                (hasServerName ? "sni:" : "ip:") + destinationHost + ":" + destinationPort,
                                hasServerName ? destinationHost : null,
                                destinationAddress,
                                destinationPort,
                                anySiteLocal(stringArray(row.get("destination_addresses")), internalAddresses),
                                (String) row.get("source_address"),
                                (String) row.get("source_mac"),
                                destinationHost,
                                destinationPort,
                                "TCP",
                                timestampArray(row.get("timestamps")),
                                enrichment
                        ));
                    } catch (Exception e) {
                        LOG.error("Could not read TLS beacon candidate.", e);
                    }
                });

        return result;
    }

    private static final String SOCKS_TUNNELS_CTE = "tunnels AS (SELECT l.source_address, l.source_mac, " +
            "l.destination_address AS proxy_address, l.destination_port AS proxy_port, l.destination_mac AS proxy_mac, " +
            "COALESCE(s.tunneled_destination_host, host(s.tunneled_destination_address)) AS destination_host, " +
            "host(s.tunneled_destination_address) AS destination_address, s.tunneled_destination_port AS destination_port, " +
            "s.socks_type, s.username, s.established_at, s.tap_uuid, s.tcp_session_key, s.tunneled_bytes " +
            "FROM socks_tunnels s JOIN l4_sessions l ON l.tap_uuid = s.tap_uuid " +
            "AND l.session_key = s.tcp_session_key AND l.l4_type = 'TCP' " +
            "WHERE s.tap_uuid IN (<taps>) AND s.established_at >= :since AND s.established_at <= :until " +
            "AND COALESCE(s.tunneled_destination_host, host(s.tunneled_destination_address)) IS NOT NULL) ";

    private List<Candidate> readSocksCandidates(Handle handle,
                                                List<UUID> taps,
                                                DateTime since,
                                                DateTime activitySince,
                                                DateTime until,
                                                BeaconsConfiguration config,
                                                InternalAddresses.Rules internalAddresses) {
        List<Candidate> result = Lists.newArrayList();
        handle.createQuery("WITH " + SOCKS_TUNNELS_CTE +
                        ", active AS (SELECT DISTINCT source_address, source_mac, destination_host, destination_port " +
                        "FROM tunnels WHERE established_at >= :activity_since) " +
                        "SELECT host(t.source_address) AS source_address, t.source_mac, t.destination_host, " +
                        "t.destination_port, " +
                        "(array_agg(t.destination_address ORDER BY t.established_at DESC))[1] AS destination_address, " +
                        "(array_agg(host(t.proxy_address) ORDER BY t.established_at DESC))[1] AS proxy_address, " +
                        "(array_agg(t.proxy_port ORDER BY t.established_at DESC))[1] AS proxy_port, " +
                        "(array_agg(t.socks_type ORDER BY t.established_at DESC))[1] AS socks_type, " +
                        "(array_agg(t.username ORDER BY t.established_at DESC))[1] AS username, " +
                        "array_agg(t.established_at ORDER BY t.established_at) AS timestamps " +
                        "FROM tunnels t JOIN active a ON a.source_address = t.source_address " +
                        "AND a.source_mac IS NOT DISTINCT FROM t.source_mac " +
                        "AND a.destination_host = t.destination_host AND a.destination_port = t.destination_port " +
                        "GROUP BY t.source_address, t.source_mac, t.destination_host, t.destination_port " +
                        "HAVING COUNT(*) >= :minimum_checkins")
                .bindList("taps", taps)
                .bind("since", since)
                .bind("activity_since", activitySince)
                .bind("until", until)
                .bind("minimum_checkins", config.minimumCheckins())
                .mapToMap()
                .forEach(row -> {
                    try {
                        String destinationHost = (String) row.get("destination_host");
                        String destinationAddress = (String) row.get("destination_address");
                        int destinationPort = (Integer) row.get("destination_port");
                        String proxyAddress = (String) row.get("proxy_address");

                        // Tunneled destination addresses are only known for some SOCKS requests. We fall back to
                        // the proxy address to decide if this is a site-local destination.
                        boolean siteLocal = destinationAddress != null && isValidAddress(destinationAddress)
                                ? isSiteLocal(destinationAddress, internalAddresses)
                                : isSiteLocal(proxyAddress, internalAddresses);

                        Map<String, Object> enrichment = Maps.newHashMap();
                        putIfNotNull(enrichment, "socks_type", row.get("socks_type"));
                        putIfNotNull(enrichment, "username", row.get("username"));
                        putIfNotNull(enrichment, "proxy_address", proxyAddress);
                        putIfNotNull(enrichment, "proxy_port", row.get("proxy_port"));
                        putIfNotNull(enrichment, "tunneled_destination_host", row.get("destination_host"));

                        result.add(new Candidate(
                                BeaconType.SOCKS,
                                "socks:" + destinationHost + ":" + destinationPort,
                                destinationHost,
                                destinationAddress != null && isValidAddress(destinationAddress) ? destinationAddress : null,
                                destinationPort,
                                siteLocal,
                                (String) row.get("source_address"),
                                (String) row.get("source_mac"),
                                destinationHost,
                                destinationPort,
                                "TCP",
                                timestampArray(row.get("timestamps")),
                                enrichment
                        ));
                    } catch (Exception e) {
                        LOG.error("Could not read SOCKS beacon candidate.", e);
                    }
                });

        return result;
    }

    private List<Candidate> readDnsCandidates(Handle handle,
                                              List<UUID> taps,
                                              DateTime since,
                                              DateTime activitySince,
                                              DateTime until,
                                              BeaconsConfiguration config) {
        List<Candidate> result = Lists.newArrayList();
        handle.createQuery("WITH active AS (SELECT DISTINCT client_address, client_mac, " +
                        "COALESCE(data_value_etld, data_value) AS domain FROM dns_log " +
                        "WHERE tap_uuid IN (<taps>) AND dns_type = 'query' AND timestamp >= :activity_since " +
                        "AND timestamp <= :until AND data_value IS NOT NULL) " +
                        "SELECT host(d.client_address) AS source_address, d.client_mac AS source_mac, " +
                        "COALESCE(d.data_value_etld, d.data_value) AS domain, " +
                        "array_agg(DISTINCT d.data_type) AS dns_types, " +
                        "array_agg(DISTINCT host(d.server_address)) AS servers, " +
                        "array_agg(DISTINCT d.data_value) AS names, " +
                        "array_agg(d.timestamp ORDER BY d.timestamp) AS timestamps " +
                        "FROM dns_log d JOIN active a ON a.client_address = d.client_address " +
                        "AND a.client_mac IS NOT DISTINCT FROM d.client_mac " +
                        "AND a.domain = COALESCE(d.data_value_etld, d.data_value) " +
                        "WHERE d.tap_uuid IN (<taps>) AND d.dns_type = 'query' AND d.timestamp >= :since " +
                        "AND d.timestamp <= :until " +
                        "GROUP BY d.client_address, d.client_mac, COALESCE(d.data_value_etld, d.data_value) " +
                        "HAVING COUNT(*) >= :minimum_checkins")
                .bindList("taps", taps)
                .bind("since", since)
                .bind("activity_since", activitySince)
                .bind("until", until)
                .bind("minimum_checkins", config.minimumCheckins())
                .mapToMap()
                .forEach(row -> {
                    try {
                        String domain = (String) row.get("domain");

                        if (domain == null || domain.isEmpty() || isReverseLookupName(domain)) {
                            return;
                        }

                        List<String> names = stringArray(row.get("names"));

                        Map<String, Object> enrichment = Maps.newHashMap();
                        enrichment.put("dns_types", stringArray(row.get("dns_types")));
                        enrichment.put("dns_servers", stringArray(row.get("servers")));
                        enrichment.put("distinct_name_count", names.size());
                        // Enough names to show what the beacon queries, without blowing up the enrichment.
                        enrichment.put("names", names.stream().limit(25).collect(Collectors.toList()));

                        result.add(new Candidate(
                                BeaconType.DNS,
                                "dns:" + domain,
                                domain,
                                null,
                                null,
                                isLocalDomainName(domain),
                                (String) row.get("source_address"),
                                (String) row.get("source_mac"),
                                domain,
                                null,
                                "UDP",
                                timestampArray(row.get("timestamps")),
                                enrichment
                        ));
                    } catch (Exception e) {
                        LOG.error("Could not read DNS beacon candidate.", e);
                    }
                });

        return result;
    }

    /*
     * Reads the connections of the pending candidates from each one's detail start on. The candidates are passed as
     * a VALUES list and the result rows carry the index of their candidate in the chunk.
     */
    private Map<Integer, List<Detail>> readDetails(Handle handle,
                                                   DetailSource source,
                                                   List<Pending> chunk,
                                                   List<UUID> taps,
                                                   DateTime until) {
        StringBuilder values = new StringBuilder();
        DateTime minimumSince = null;
        for (int i = 0; i < chunk.size(); i++) {
            if (i > 0) {
                values.append(", ");
            }
            values.append("(").append(i)
                    .append(", CAST(:src").append(i).append(" AS inet)")
                    .append(", CAST(:mac").append(i).append(" AS text)")
                    .append(", CAST(:host").append(i).append(" AS text)")
                    .append(", CAST(:port").append(i).append(" AS integer)")
                    .append(", CAST(:l4type").append(i).append(" AS text)")
                    .append(", CAST(:since").append(i).append(" AS timestamptz))");
            DateTime since = chunk.get(i).detailSince();
            minimumSince = minimumSince == null ? since : earlier(minimumSince, since);
        }

        String candidates = "(VALUES " + values + ") AS v(i, source_address, source_mac, destination_host, " +
                "destination_port, l4_type, since) ";

        String sql;
        switch (source) {
            case L4:
                sql = "SELECT v.i, s.start_time AS ts, host(s.destination_address) AS destination_address, " +
                        "s.destination_mac, s.tap_uuid::text AS tap_uuid, s.session_key, " +
                        "s.bytes_rx_count AS bytes_rx, s.bytes_tx_count AS bytes_tx, NULL::bigint AS bytes_total " +
                        "FROM " + candidates + "JOIN l4_sessions s ON s.l4_type = v.l4_type " +
                        "AND s.source_address = v.source_address AND s.source_mac IS NOT DISTINCT FROM v.source_mac " +
                        "AND s.destination_address = v.destination_host::inet AND s.destination_port = v.destination_port " +
                        "WHERE s.tap_uuid IN (<taps>) AND s.start_time >= :minimum_since AND s.start_time >= v.since " +
                        "AND s.start_time <= :until " + l4TagCondition("s.") + "ORDER BY s.start_time";
                break;
            case TLS:
                sql = "SELECT v.i, t.established_at AS ts, host(t.destination_address) AS destination_address, " +
                        "t.destination_mac, t.tap_uuid::text AS tap_uuid, t.tcp_session_key AS session_key, " +
                        "t.server_app_data_bytes AS bytes_rx, t.client_app_data_bytes AS bytes_tx, t.bytes_count AS bytes_total " +
                        "FROM " + candidates + "JOIN tls_sessions t ON t.source_address = v.source_address " +
                        "AND t.source_mac IS NOT DISTINCT FROM v.source_mac " +
                        "AND COALESCE(t.server_name, host(t.destination_address)) = v.destination_host " +
                        "AND t.destination_port = v.destination_port " +
                        "WHERE t.tap_uuid IN (<taps>) AND t.established_at >= :minimum_since " +
                        "AND t.established_at >= v.since AND t.established_at <= :until ORDER BY t.established_at";
                break;
            case SOCKS:
                sql = "WITH " + SOCKS_TUNNELS_CTE +
                        "SELECT v.i, t.established_at AS ts, host(t.proxy_address) AS destination_address, " +
                        "t.proxy_mac AS destination_mac, t.tap_uuid::text AS tap_uuid, t.tcp_session_key AS session_key, " +
                        "NULL::bigint AS bytes_rx, NULL::bigint AS bytes_tx, t.tunneled_bytes AS bytes_total " +
                        "FROM " + candidates + "JOIN tunnels t ON t.source_address = v.source_address " +
                        "AND t.source_mac IS NOT DISTINCT FROM v.source_mac " +
                        "AND t.destination_host = v.destination_host AND t.destination_port = v.destination_port " +
                        "WHERE t.established_at >= v.since ORDER BY t.established_at";
                break;
            default:
                sql = "SELECT v.i, d.timestamp AS ts, host(d.server_address) AS destination_address, " +
                        "d.server_mac AS destination_mac, d.tap_uuid::text AS tap_uuid, NULL::text AS session_key, " +
                        "NULL::bigint AS bytes_rx, NULL::bigint AS bytes_tx, NULL::bigint AS bytes_total " +
                        "FROM " + candidates + "JOIN dns_log d ON d.client_address = v.source_address " +
                        "AND d.client_mac IS NOT DISTINCT FROM v.source_mac " +
                        "AND COALESCE(d.data_value_etld, d.data_value) = v.destination_host " +
                        "WHERE d.tap_uuid IN (<taps>) AND d.dns_type = 'query' AND d.timestamp >= :minimum_since " +
                        "AND d.timestamp >= v.since AND d.timestamp <= :until ORDER BY d.timestamp";
                break;
        }

        org.jdbi.v3.core.statement.Query query = handle.createQuery(sql)
                .bindList("taps", taps)
                .bind("until", until);

        // JDBI rejects bindings a statement does not use.
        switch (source) {
            case L4:
                query.bind("minimum_since", minimumSince).bind("excluded_tags", String.join(",", EXCLUDED_L4_TAGS));
                break;
            case SOCKS:
                query.bind("since", minimumSince);
                break;
            default:
                query.bind("minimum_since", minimumSince);
                break;
        }

        for (int i = 0; i < chunk.size(); i++) {
            Candidate c = chunk.get(i).candidate();
            query.bind("src" + i, c.sourceAddress)
                    .bind("mac" + i, c.sourceMac)
                    .bind("host" + i, c.groupHost)
                    .bind("port" + i, c.groupPort)
                    .bind("l4type" + i, c.l4Type)
                    .bind("since" + i, chunk.get(i).detailSince());
        }

        Map<Integer, List<Detail>> result = Maps.newHashMap();
        query.mapToMap().forEach(row -> {
            int i = ((Number) row.get("i")).intValue();
            result.computeIfAbsent(i, k -> Lists.newArrayList()).add(new Detail(
                    toDateTime(row.get("ts")),
                    (String) row.get("destination_address"),
                    (String) row.get("destination_mac"),
                    (String) row.get("tap_uuid"),
                    (String) row.get("session_key"),
                    toLong(row.get("bytes_rx")),
                    toLong(row.get("bytes_tx")),
                    toLong(row.get("bytes_total"))
            ));
        });

        return result;
    }

    private static DateTime toDateTime(Object value) {
        if (value instanceof Timestamp) {
            return new DateTime(((Timestamp) value).getTime());
        }

        if (value instanceof java.time.OffsetDateTime) {
            return new DateTime(((java.time.OffsetDateTime) value).toInstant().toEpochMilli());
        }

        return new DateTime(value);
    }

    @Nullable
    private static Long toLong(@Nullable Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private void raiseNewBeaconAlert(BeaconEntry beacon,
                                     Candidate candidate,
                                     AlertOrigin origin,
                                     UUID organizationId,
                                     UUID tenantId) {
        Map<String, String> attributes = beaconAttributes(beacon);
        attributes.put("source_address", candidate.sourceAddress);

        nzyme.getDetectionAlertService().raiseAlert(
                organizationId,
                tenantId,
                null,
                origin,
                DetectionType.BEACON_NEW,
                Subsystem.ETHERNET,
                "New " + BeaconType.valueOf(beacon.type()).getHumanReadable() + " \"" + beacon.name()
                        + "\" to [" + destinationDescription(beacon) + "] detected.",
                attributes,
                Set.of("beacon_uuid")
        );
    }

    private void raiseNewSourceAlert(BeaconEntry beacon,
                                     BeaconSourceEntry source,
                                     AlertOrigin origin,
                                     UUID organizationId,
                                     UUID tenantId) {
        Map<String, String> attributes = beaconAttributes(beacon);
        attributes.put("source_address", source.sourceAddress());
        if (source.sourceMac() != null) {
            attributes.put("source_mac", source.sourceMac());
        }

        nzyme.getDetectionAlertService().raiseAlert(
                organizationId,
                tenantId,
                null,
                origin,
                DetectionType.BEACON_NEW_SOURCE,
                Subsystem.ETHERNET,
                "New device [" + source.sourceAddress() + "] joined " + BeaconType.valueOf(beacon.type()).getHumanReadable()
                        + " \"" + beacon.name() + "\" to [" + destinationDescription(beacon) + "].",
                attributes,
                Set.of("beacon_uuid", "source_address")
        );
    }

    private void raiseActivityAlert(BeaconEntry beacon,
                                    DetectionType type,
                                    AlertOrigin origin,
                                    UUID organizationId,
                                    UUID tenantId) {
        nzyme.getDetectionAlertService().raiseAlert(
                organizationId,
                tenantId,
                null,
                origin,
                type,
                Subsystem.ETHERNET,
                "Activity on " + beacon.classification().toLowerCase() + " " + BeaconType.valueOf(beacon.type()).getHumanReadable()
                        + " \"" + beacon.name() + "\" to [" + destinationDescription(beacon) + "] detected.",
                beaconAttributes(beacon),
                Set.of("beacon_uuid")
        );
    }

    private Map<String, String> beaconAttributes(BeaconEntry beacon) {
        Map<String, String> attributes = Maps.newHashMap();
        attributes.put("beacon_uuid", beacon.uuid().toString());
        attributes.put("beacon_name", beacon.name());
        attributes.put("beacon_type", beacon.type());
        attributes.put("classification", beacon.classification());
        attributes.put("destination", destinationDescription(beacon));
        if (beacon.destinationHost() != null) {
            attributes.put("destination_host", beacon.destinationHost());
        }
        if (beacon.destinationAddress() != null) {
            attributes.put("destination_address", beacon.destinationAddress());
        }
        if (beacon.destinationPort() != null) {
            attributes.put("destination_port", String.valueOf(beacon.destinationPort()));
        }

        return attributes;
    }

    public static String destinationDescription(BeaconEntry beacon) {
        String host = beacon.destinationHost() != null ? beacon.destinationHost() : beacon.destinationAddress();
        if (beacon.destinationPort() == null) {
            return host;
        }

        return Tools.addressWithPort(host, beacon.destinationPort());
    }

    static boolean isMoreSpecificType(BeaconType candidateType, String existingType) {
        boolean existingIsGeneric = BeaconType.TCP.name().equals(existingType)
                || BeaconType.UDP.name().equals(existingType);
        boolean candidateIsSpecific = candidateType == BeaconType.HTTP || candidateType == BeaconType.SSH
                || candidateType == BeaconType.TLS;

        return existingIsGeneric && candidateIsSpecific;
    }

    private static String sourceKey(long beaconId, String address, @Nullable String mac) {
        return beaconId + "/" + address + "/" + (mac == null ? "" : mac.toUpperCase());
    }

    @Nullable
    private String serializeEnrichment(Map<String, Object> enrichment) {
        if (enrichment == null || enrichment.isEmpty()) {
            return null;
        }

        try {
            return om.writeValueAsString(enrichment);
        } catch (JacksonException e) {
            LOG.error("Could not serialize beacon enrichment.", e);
            return null;
        }
    }

    private static void putIfNotNull(Map<String, Object> map, String key, @Nullable Object value) {
        if (value != null) {
            map.put(key, value);
        }
    }

    private static List<DateTime> timestampArray(Object value) throws SQLException {
        List<DateTime> result = Lists.newArrayList();
        if (value == null) {
            return result;
        }

        for (Object o : (Object[]) ((Array) value).getArray()) {
            if (o != null) {
                result.add(new DateTime(((Timestamp) o).getTime()));
            }
        }

        return result;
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

    private static boolean anySiteLocal(List<String> addresses, InternalAddresses.Rules internalAddresses) {
        for (String address : addresses) {
            if (address != null && isSiteLocal(address, internalAddresses)) {
                return true;
            }
        }

        return false;
    }

    public static boolean isValidAddress(String address) {
        if (address == null) {
            return false;
        }

        return address.matches("^[0-9a-fA-F:.]+$") && (address.contains(":") || address.chars().filter(c -> c == '.').count() == 3);
    }

    public static boolean isMulticast(@Nullable String address) {
        if (!isValidAddress(address)) {
            return false;
        }

        try {
            return InetAddress.getByName(address).isMulticastAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }

    public static boolean isSiteLocal(String address, InternalAddresses.Rules internalAddresses) {
        if (!isValidAddress(address)) {
            return false;
        }

        try {
            InetAddress a = InetAddress.getByName(address);
            return internalAddresses.isSiteLocal(a) || a.isLoopbackAddress() || a.isAnyLocalAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }

    public static boolean isReverseLookupName(String name) {
        String lower = name.toLowerCase();
        return lower.endsWith(".in-addr.arpa") || lower.endsWith(".ip6.arpa")
                || lower.equals("in-addr.arpa") || lower.equals("ip6.arpa");
    }

    public static boolean isLocalDomainName(String name) {
        String lower = name.toLowerCase();
        return !lower.contains(".") || lower.endsWith(".local") || lower.endsWith(".localdomain")
                || lower.endsWith(".lan") || lower.endsWith(".home") || lower.endsWith(".internal")
                || lower.endsWith(".home.arpa") || lower.endsWith(".arpa") || lower.endsWith(".corp")
                || lower.endsWith(".intranet") || lower.endsWith(".private");
    }

}
