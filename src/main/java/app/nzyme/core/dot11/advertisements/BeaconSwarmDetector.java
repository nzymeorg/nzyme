package app.nzyme.core.dot11.advertisements;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.detection.alerts.AlertOrigin;
import app.nzyme.core.detection.alerts.DetectionType;
import app.nzyme.core.taps.Tap;
import app.nzyme.plugin.Subsystem;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.joda.time.DateTime;

import java.sql.Timestamp;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/*
 * Networks are counted, not BSSIDs or SSIDs: a new SSID on every BSSID of a building is one network, and so
 * is one new BSSID that advertises many SSIDs. A transmitter that sends the same few SSIDs from many addresses
 * has few networks, so the BSSIDs of one fingerprint are counted as well, with a limit that a new SSID on
 * the BSSIDs in range of a tap stays under.
 */
class BeaconSwarmDetector {

    private static final Logger LOG = LogManager.getLogger(BeaconSwarmDetector.class);

    static final int MAX_BSSIDS_PER_NETWORK = 8;
    private static final int MAX_BSSIDS = AdvertisementAnomalyDetector.MAX_BSSIDS;
    static final int MAX_CONNECTED_SSIDS = 16;

    // A tap that has just been set up or moved records every BSSID for the first time.
    private static final int MINIMUM_TAP_HISTORY_HOURS = 24;

    static final int MAX_NEW_BSSIDS_PER_RUN = 2000;

    /*
     * BSSIDs that stay on air keep an anomaly going for this long after the last one joined it. BSSIDs of real
     * networks that a tap hears for the first time, after it was moved for example, would keep it going for good,
     * and a swarm that begins later would be one more part of it.
     */
    static final int MEMBERS_KEEP_ALIVE_HOURS = 6;

    private static final int MAX_CLIENT_REPORTS = 50000;

    private static final long TENANT_BUDGET_MS = 10000;

    private static final String SAVEPOINT = "tap";

    private final NzymeNode nzyme;

    BeaconSwarmDetector(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    private record Active(long id, UUID uuid, DateTime firstSeen, DateTime evaluatedUntil,
                          @Nullable BeaconSwarmRule rule) { }

    private record Swarm(Set<String> bssids, @Nullable BeaconSwarmRule rule) { }

    private record Unknown(String bssid, boolean recordedBefore) { }

    private record Advertisement(String bssid, String ssid, DateTime firstSeen, DateTime lastSeen, long beaconFrames,
                                 long probeResponseFrames, @Nullable Integer signalMin, @Nullable Integer signalMax,
                                 @Nullable String fingerprint) { }

    private static final class Network {
        private final Set<String> bssids = new TreeSet<>();
        private DateTime firstSeen;
        private DateTime lastSeen;
        private long beaconFrames;
        private long probeResponseFrames;
        private Integer signalMin;
        private Integer signalMax;
        private String fingerprint;
    }

    private static final class ClientActivity {
        private long answeredFrames;
        private long txFrames;
        private long rxFrames;
        private long connectionFrames;
        private DateTime firstSeen;
        private DateTime lastSeen;
        private final Set<String> answeredSsids = new TreeSet<>();
        private final Set<String> connectedSsids = new TreeSet<>();

        private boolean connected() {
            return txFrames > 0 || connectionFrames > 0;
        }

        private void seen(DateTime first, DateTime last) {
            if (firstSeen == null || first.isBefore(firstSeen)) {
                firstSeen = first;
            }
            if (lastSeen == null || last.isAfter(lastSeen)) {
                lastSeen = last;
            }
        }
    }

    void evaluate(Handle handle,
                  Map<UUID, Tap> taps,
                  DateTime from,
                  DateTime until,
                  AdvertisementDetectionConfiguration config,
                  AdvertisementExclusions.Enabled exclusions,
                  UUID organizationId,
                  UUID tenantId,
                  int[] created) {
        long deadline = System.currentTimeMillis() + TENANT_BUDGET_MS;
        int evaluated = 0;

        // Another tap comes first in every run, so that a run that does not get to all taps skips other taps next time.
        List<UUID> inTurn = Lists.newArrayList(new TreeSet<>(taps.keySet()));
        Collections.rotate(inTurn, -(int) ((until.getMillis() / 60000) % inTurn.size()));

        for (UUID tapUuid : inTurn) {
            if (System.currentTimeMillis() >= deadline) {
                LOG.warn("Beacon swarm detection of tenant [{}/{}] looked at <{}> of <{}> taps in its time for " +
                        "one run. The others wait for the next run.", organizationId, tenantId, evaluated, taps.size());
                break;
            }

            evaluated++;

            // One tap that cannot be evaluated must not keep the others from being evaluated.
            handle.savepoint(SAVEPOINT);
            try {
                evaluate(handle, taps.get(tapUuid), from, until, config, exclusions, organizationId, tenantId,
                        created);
                handle.releaseSavepoint(SAVEPOINT);
            } catch (Exception e) {
                handle.rollbackToSavepoint(SAVEPOINT);
                LOG.error("Could not evaluate the BSSIDs that tap [{}] recorded for the first time. " +
                        "Skipping it in this run.", tapUuid, e);
            }
        }
    }

    private void evaluate(Handle handle,
                          Tap tap,
                          DateTime from,
                          DateTime until,
                          AdvertisementDetectionConfiguration config,
                          AdvertisementExclusions.Enabled exclusions,
                          UUID organizationId,
                          UUID tenantId,
                          int[] created) {
        Active active = findActive(handle, tap.uuid(), from, until);
        if (active == null && !hasHistory(handle, tap.uuid(), from)) {
            return;
        }

        Set<String> members = active == null ? Set.of() : findMembers(handle, active.id());

        List<String> fresh = findNewBssids(handle, tap.uuid(), active, from, until);
        if (fresh.isEmpty() && members.isEmpty()) {
            return;
        }

        DateTime countedFrom = from;
        if (active != null && active.evaluatedUntil().isAfter(from)) {
            countedFrom = active.evaluatedUntil().isAfter(until) ? until : active.evaluatedUntil();
        }

        Set<String> looked = Sets.newHashSet(fresh);
        looked.addAll(members);
        List<Advertisement> all = findAdvertisements(handle, tap.uuid(), looked, from, until, countedFrom);
        List<Advertisement> advertisements = all;

        // An exclusion matched if its BSSIDs would have been part of a swarm.
        if (!exclusions.fingerprints().isEmpty()) {
            advertisements = all.stream()
                    .filter(a -> a.fingerprint() == null || !exclusions.fingerprints().containsKey(a.fingerprint()))
                    .toList();

            if (advertisements.size() < all.size()) {
                Set<String> unfiltered = swarmOf(all, Sets.newHashSet(fresh), config).bssids();
                Set<Long> matched = Sets.newTreeSet();
                for (Advertisement a : all) {
                    if (a.fingerprint() != null && exclusions.fingerprints().containsKey(a.fingerprint())
                            && (unfiltered.contains(a.bssid()) || members.contains(a.bssid()))) {
                        matched.add(exclusions.fingerprints().get(a.fingerprint()));
                    }
                }

                for (long exclusion : matched) {
                    nzyme.getDot11().advertisementExclusions().recordMatch(handle, exclusion, until);
                }
            }
        }

        Swarm found = swarmOf(advertisements, Sets.newHashSet(fresh), config);
        Set<String> swarm = found.bssids();

        if (active == null) {
            if (swarm.isEmpty() || created[0] >= AdvertisementAnomalyDetector.MAX_NEW_ANOMALIES_PER_RUN) {
                return;
            }
        }

        List<Advertisement> recorded = advertisements.stream()
                .filter(a -> swarm.contains(a.bssid()) || members.contains(a.bssid()))
                .toList();

        if (recorded.isEmpty()) {
            return;
        }

        DateTime firstSeen = recorded.stream().map(Advertisement::firstSeen).min(Comparator.naturalOrder())
                .orElseThrow();
        DateTime lastSeen = recorded.stream().map(Advertisement::lastSeen).max(Comparator.naturalOrder())
                .orElseThrow();
        DateTime lastJoined = recorded.stream().filter(a -> swarm.contains(a.bssid()))
                .map(Advertisement::firstSeen).max(Comparator.naturalOrder()).orElse(null);

        if (active == null) {
            int threshold = switch (found.rule()) {
                case NETWORKS -> config.beaconSwarmMinimumNetworks();
                case NETWORKS_OF_ONE_FINGERPRINT -> config.beaconSwarmMinimumNetworksOfOneFingerprint();
                case BSSIDS_OF_ONE_FINGERPRINT -> config.beaconSwarmMinimumBssidsOfOneFingerprint();
            };

            active = create(handle, tap.uuid(), firstSeen, lastSeen, from, threshold, found.rule());
            created[0]++;
        }

        int size = active.rule() == BeaconSwarmRule.BSSIDS_OF_ONE_FINGERPRINT
                ? distinctBssids(advertisements, swarm) : networks(advertisements, swarm);

        storeNetworks(handle, active, tap.uuid(), recorded);
        storeMembers(handle, active, tap.uuid());
        storeClients(handle, active, tap.uuid(), recorded, countedFrom, until);

        handle.createUpdate("UPDATE dot11_advertisement_anomalies AS anomaly SET " +
                        "first_seen = LEAST(first_seen, :first_seen), last_seen = GREATEST(last_seen, :last_seen), " +
                        "evaluated_until = GREATEST(evaluated_until, :until), peak = GREATEST(peak, :peak), " +
                        "last_joined_at = GREATEST(last_joined_at, CAST(:last_joined AS timestamptz)), " +
                        "beacon_frames = beacon_frames + :beacon_frames, " +
                        "proberesp_frames = proberesp_frames + :proberesp_frames, " +
                        "ssid_count = (SELECT COUNT(*) FROM dot11_advertisement_anomaly_ssids " +
                        "WHERE anomaly_id = anomaly.id), " +
                        "requested_ssid_count = (SELECT COUNT(*) FROM dot11_advertisement_anomaly_ssids " +
                        "WHERE anomaly_id = anomaly.id AND requested_by_count > 0), " +
                        "bssid_count = (SELECT COUNT(*) FROM dot11_advertisement_anomaly_bssids " +
                        "WHERE anomaly_id = anomaly.id), " +
                        "fingerprint_count = (SELECT COUNT(DISTINCT fingerprint) " +
                        "FROM dot11_advertisement_anomaly_ssids WHERE anomaly_id = anomaly.id), " +
                        "client_count = (SELECT COUNT(*) FROM dot11_advertisement_anomaly_clients " +
                        "WHERE anomaly_id = anomaly.id), " +
                        "sample_ssids = ARRAY(SELECT ssid FROM dot11_advertisement_anomaly_ssids " +
                        "WHERE anomaly_id = anomaly.id ORDER BY first_seen ASC, ssid ASC LIMIT :sample_ssids), " +
                        "updated_at = NOW() WHERE id = :id")
                .bind("id", active.id())
                .bind("first_seen", firstSeen)
                .bind("last_seen", lastSeen)
                .bind("until", until)
                .bind("last_joined", lastJoined == null ? null : new Timestamp(lastJoined.getMillis()))
                .bind("peak", size)
                .bind("beacon_frames", recorded.stream().mapToLong(Advertisement::beaconFrames).sum())
                .bind("proberesp_frames", recorded.stream().mapToLong(Advertisement::probeResponseFrames).sum())
                .bind("sample_ssids", AdvertisementAnomalyDetector.MAX_SAMPLE_SSIDS)
                .execute();

        if (config.alertOnBeaconSwarm()) {
            try {
                raiseAlert(tap, active.uuid(), organizationId, tenantId);
            } catch (Exception e) {
                LOG.error("Could not raise alert for advertisement anomaly [{}].", active.uuid(), e);
            }
        }
    }

    private static Swarm swarmOf(List<Advertisement> advertisements,
                                 Set<String> fresh,
                                 AdvertisementDetectionConfiguration config) {
        if (networks(advertisements, fresh) >= config.beaconSwarmMinimumNetworks()) {
            return new Swarm(fresh, BeaconSwarmRule.NETWORKS);
        }

        Map<String, Set<String>> byFingerprint = Maps.newHashMap();
        for (Advertisement a : advertisements) {
            if (fresh.contains(a.bssid()) && a.fingerprint() != null) {
                byFingerprint.computeIfAbsent(a.fingerprint(), f -> Sets.newHashSet()).add(a.bssid());
            }
        }

        Set<String> swarm = Sets.newHashSet();
        BeaconSwarmRule rule = null;
        for (Set<String> bssids : byFingerprint.values()) {
            if (networks(advertisements, bssids) >= config.beaconSwarmMinimumNetworksOfOneFingerprint()) {
                swarm.addAll(bssids);
                rule = BeaconSwarmRule.NETWORKS_OF_ONE_FINGERPRINT;
            } else if (bssids.size() >= config.beaconSwarmMinimumBssidsOfOneFingerprint()) {
                swarm.addAll(bssids);
                if (rule == null) {
                    rule = BeaconSwarmRule.BSSIDS_OF_ONE_FINGERPRINT;
                }
            }
        }

        return new Swarm(swarm, rule);
    }

    private static int distinctBssids(List<Advertisement> advertisements, Set<String> bssids) {
        return (int) advertisements.stream().map(Advertisement::bssid).filter(bssids::contains).distinct().count();
    }

    private static int networks(List<Advertisement> advertisements, Set<String> bssids) {
        Set<String> advertising = Sets.newHashSet();
        Set<String> ssids = Sets.newHashSet();
        for (Advertisement a : advertisements) {
            if (bssids.contains(a.bssid())) {
                advertising.add(a.bssid());
                ssids.add(a.ssid());
            }
        }

        return Math.min(advertising.size(), ssids.size());
    }

    // A tap that recorded nothing since the anomaly was last seen was off, so the anomaly did not end.
    @Nullable
    private Active findActive(Handle handle, UUID tapUuid, DateTime from, DateTime until) {
        return handle.createQuery("SELECT id, uuid, first_seen, evaluated_until, detection_rule " +
                        "FROM (SELECT * FROM dot11_advertisement_anomalies WHERE tap_uuid = :tap_uuid " +
                        "AND anomaly_type = :anomaly_type AND first_seen <= :before " +
                        "ORDER BY last_seen DESC LIMIT 1) AS latest " +
                        "WHERE COALESCE(latest.last_joined_at, latest.first_seen) >= :joined_since " +
                        "AND (latest.last_seen >= :since OR NOT EXISTS (SELECT 1 FROM dot11_bssids AS reports " +
                        "WHERE reports.tap_uuid = :tap_uuid AND reports.created_at < :from " +
                        "AND reports.created_at > latest.last_seen + make_interval(mins => :gap)))")
                .bind("tap_uuid", tapUuid)
                .bind("anomaly_type", AdvertisementAnomalyType.BEACON_SWARM.name())
                .bind("since", from.minusMinutes(AdvertisementAnomalyDetector.MERGE_GAP_MINUTES))
                .bind("from", from)
                .bind("gap", AdvertisementAnomalyDetector.MERGE_GAP_MINUTES)
                .bind("joined_since", until.minusHours(MEMBERS_KEEP_ALIVE_HOURS))
                .bind("before", until.plusMinutes(AdvertisementAnomalyDetector.MERGE_GAP_MINUTES))
                .map((rs, ctx) -> new Active(
                        rs.getLong("id"),
                        UUID.fromString(rs.getString("uuid")),
                        new DateTime(rs.getTimestamp("first_seen")),
                        new DateTime(rs.getTimestamp("evaluated_until")),
                        BeaconSwarmRule.of(rs.getString("detection_rule"))
                ))
                .findFirst()
                .orElse(null);
    }

    private Active create(Handle handle, UUID tapUuid, DateTime firstSeen, DateTime lastSeen,
                          DateTime evaluatedUntil, int threshold, BeaconSwarmRule rule) {
        return handle.createQuery("INSERT INTO dot11_advertisement_anomalies(tap_uuid, anomaly_type, " +
                        "first_seen, last_seen, evaluated_until, ssid_count, requested_ssid_count, client_count, " +
                        "peak, threshold, beacon_frames, proberesp_frames, dropped_ssid_frames, sample_ssids, " +
                        "bssid_count, fingerprint_count, detection_rule, last_joined_at, created_at, updated_at) " +
                        "VALUES(:tap_uuid, :anomaly_type, :first_seen, :last_seen, :evaluated_until, 0, 0, 0, 0, " +
                        ":threshold, 0, 0, 0, '{}', 0, 0, :detection_rule, :first_seen, NOW(), NOW()) " +
                        "RETURNING id, uuid")
                .bind("tap_uuid", tapUuid)
                .bind("anomaly_type", AdvertisementAnomalyType.BEACON_SWARM.name())
                .bind("first_seen", firstSeen)
                .bind("last_seen", lastSeen)
                .bind("evaluated_until", evaluatedUntil)
                .bind("threshold", threshold)
                .bind("detection_rule", rule.name())
                .map((rs, ctx) -> new Active(
                        rs.getLong("id"), UUID.fromString(rs.getString("uuid")), firstSeen, evaluatedUntil, rule
                ))
                .one();
    }

    private Set<String> findMembers(Handle handle, long anomalyId) {
        return Sets.newHashSet(handle.createQuery("SELECT bssid FROM dot11_advertisement_anomaly_bssids " +
                        "WHERE anomaly_id = :anomaly_id")
                .bind("anomaly_id", anomalyId)
                .mapTo(String.class)
                .list());
    }

    private void storeMembers(Handle handle, Active anomaly, UUID tapUuid) {
        handle.createUpdate("INSERT INTO dot11_advertisement_anomaly_bssids(anomaly_id, tap_uuid, bssid) " +
                        "SELECT DISTINCT :anomaly_id, CAST(:tap_uuid AS uuid), member " +
                        "FROM dot11_advertisement_anomaly_ssids AS network " +
                        "CROSS JOIN LATERAL unnest(network.bssids) AS member WHERE network.anomaly_id = :anomaly_id " +
                        "ON CONFLICT (anomaly_id, bssid) DO NOTHING")
                .bind("anomaly_id", anomaly.id())
                .bind("tap_uuid", tapUuid.toString())
                .execute();
    }

    /*
     * The newest come first if there are more than a run looks at, so that an anomaly is seen for as long as it
     * goes on. What the tap knows of a BSSID is looked up per BSSID, in subqueries the planner cannot merge into
     * the statement: it would read all the tap ever recorded, or compare every BSSID with every report. The tap is
     * compared as text where the reports of one BSSID are read, so that they are found by BSSID and not by going
     * through all reports of the tap for every BSSID.
     */
    private List<String> findNewBssids(Handle handle, UUID tapUuid, @Nullable Active active, DateTime from,
                                       DateTime until) {
        List<Unknown> unknown = handle.createQuery("SELECT seen.bssid, known.recorded IS NOT NULL AS recorded_before " +
                        "FROM (SELECT bssid, MIN(created_at) AS first_seen FROM dot11_bssids " +
                        "WHERE tap_uuid = :tap_uuid AND created_at >= :from AND created_at < :until " +
                        "GROUP BY bssid) AS seen " +
                        "LEFT JOIN LATERAL (SELECT 1 AS recorded FROM dot11_ssids AS names " +
                        "WHERE names.tap_uuid = :tap_uuid AND names.bssid = seen.bssid " +
                        "AND names.created_at < :from LIMIT 1) AS known ON TRUE " +
                        "LEFT JOIN LATERAL (SELECT 1 AS named FROM dot11_bssids AS reports " +
                        "JOIN dot11_ssids AS names ON names.bssid_id = reports.id " +
                        "WHERE reports.bssid = seen.bssid AND CAST(reports.tap_uuid AS text) = :tap_text " +
                        "AND reports.created_at >= :from AND reports.created_at < :until LIMIT 1) AS advertised ON TRUE " +
                        "WHERE (known.recorded IS NULL OR NOT EXISTS (SELECT 1 FROM dot11_bssids AS recent " +
                        "WHERE recent.bssid = seen.bssid AND recent.tap_uuid = :tap_uuid " +
                        "AND recent.created_at >= :absent_since AND recent.created_at < :from)) " +
                        "AND advertised.named IS NOT NULL " +
                        "ORDER BY seen.first_seen DESC, seen.bssid ASC LIMIT :limit")
                .bind("tap_uuid", tapUuid)
                .bind("tap_text", tapUuid.toString())
                .bind("from", from)
                .bind("until", until)
                .bind("absent_since", from.minusMinutes(AdvertisementAnomalyDetector.MERGE_GAP_MINUTES))
                .bind("limit", MAX_NEW_BSSIDS_PER_RUN)
                .map((rs, ctx) -> new Unknown(rs.getString("bssid"), rs.getBoolean("recorded_before")))
                .list();

        List<String> back = unknown.stream().filter(Unknown::recordedBefore).map(Unknown::bssid).toList();
        Set<String> former = back.isEmpty() ? Set.of() : findFormerMembersThatAreBack(handle, tapUuid, active, back, from);

        return unknown.stream()
                .filter(u -> !u.recordedBefore() || former.contains(u.bssid()))
                .map(Unknown::bssid)
                .toList();
    }

    /*
     * Former members only count if the tap was recording in that time: a BSSID that the tap lost because the tap
     * went off was not gone. The tap is asked, not the BSSIDs: when one of them was last recorded at this tap
     * cannot be read without going through its history or through what other taps recorded of it.
     */
    private Set<String> findFormerMembersThatAreBack(Handle handle, UUID tapUuid, @Nullable Active active,
                                                     List<String> bssids, DateTime from) {
        int gap = AdvertisementAnomalyDetector.MERGE_GAP_MINUTES;

        boolean recording = handle.createQuery("SELECT NOT EXISTS (SELECT 1 FROM generate_series(0, :gap) AS start " +
                        "WHERE NOT EXISTS (SELECT 1 FROM dot11_bssids AS recorded " +
                        "WHERE recorded.tap_uuid = :tap_uuid " +
                        "AND recorded.created_at >= CAST(:since AS timestamptz) + make_interval(mins => start) " +
                        "AND recorded.created_at < CAST(:since AS timestamptz) + make_interval(mins => start + :gap)))")
                .bind("tap_uuid", tapUuid)
                .bind("since", new Timestamp(from.minusMinutes(2 * gap).getMillis()))
                .bind("gap", gap)
                .mapTo(Boolean.class)
                .one();

        if (!recording) {
            return Set.of();
        }

        return Sets.newHashSet(handle.createQuery("SELECT DISTINCT bssid FROM dot11_advertisement_anomaly_bssids " +
                        "WHERE tap_uuid = :tap_uuid AND bssid = ANY(CAST(:candidates AS text[])) " +
                        "AND anomaly_id <> :active")
                .bind("tap_uuid", tapUuid)
                .bind("candidates", bssids.toArray(new String[0]))
                .bind("active", active == null ? -1 : active.id())
                .mapTo(String.class)
                .list());
    }

    private boolean hasHistory(Handle handle, UUID tapUuid, DateTime from) {
        return handle.createQuery("SELECT EXISTS (SELECT 1 FROM dot11_bssids WHERE tap_uuid = :tap_uuid " +
                        "AND created_at < :before)")
                .bind("tap_uuid", tapUuid)
                .bind("before", from.minusHours(MINIMUM_TAP_HISTORY_HOURS))
                .mapTo(Boolean.class)
                .one();
    }

    private List<Advertisement> findAdvertisements(Handle handle, UUID tapUuid, Set<String> bssids, DateTime from,
                                                   DateTime until, DateTime countedFrom) {
        return handle.createQuery("SELECT bssids.bssid, ssids.ssid, MIN(ssids.created_at) AS first_seen, " +
                        "MAX(ssids.created_at) AS last_seen, " +
                        "COALESCE(SUM(ssids.beacon_advertisements) " +
                        "FILTER (WHERE ssids.created_at >= :counted_from), 0) AS beacon_frames, " +
                        "COALESCE(SUM(ssids.proberesp_advertisements) " +
                        "FILTER (WHERE ssids.created_at >= :counted_from), 0) AS proberesp_frames, " +
                        "MIN(ssids.signal_strength_min) AS signal_min, MAX(ssids.signal_strength_max) AS signal_max, " +
                        "MIN(bssids.fingerprints[1]) AS fingerprint " +
                        "FROM dot11_bssids AS bssids JOIN dot11_ssids AS ssids ON ssids.bssid_id = bssids.id " +
                        "WHERE bssids.tap_uuid = :tap_uuid AND bssids.bssid = ANY(CAST(:bssids AS text[])) " +
                        "AND bssids.created_at >= :from AND bssids.created_at < :until " +
                        "GROUP BY bssids.bssid, ssids.ssid ORDER BY first_seen ASC, bssids.bssid ASC, ssids.ssid ASC")
                .bind("tap_uuid", tapUuid)
                .bind("bssids", bssids.toArray(new String[0]))
                .bind("from", from)
                .bind("until", until)
                .bind("counted_from", countedFrom)
                .map((rs, ctx) -> new Advertisement(
                        rs.getString("bssid"),
                        rs.getString("ssid"),
                        new DateTime(rs.getTimestamp("first_seen")),
                        new DateTime(rs.getTimestamp("last_seen")),
                        rs.getLong("beacon_frames"),
                        rs.getLong("proberesp_frames"),
                        rs.getObject("signal_min", Integer.class),
                        rs.getObject("signal_max", Integer.class),
                        rs.getString("fingerprint")
                ))
                .list();
    }

    private void storeNetworks(Handle handle, Active anomaly, UUID tapUuid, List<Advertisement> advertisements) {
        Map<String, Network> networks = Maps.newLinkedHashMap();
        for (Advertisement a : advertisements) {
            Network network = networks.computeIfAbsent(a.ssid(), ssid -> new Network());
            network.bssids.add(a.bssid());
            network.beaconFrames += a.beaconFrames();
            network.probeResponseFrames += a.probeResponseFrames();
            if (network.firstSeen == null || a.firstSeen().isBefore(network.firstSeen)) {
                network.firstSeen = a.firstSeen();
            }
            if (network.lastSeen == null || a.lastSeen().isAfter(network.lastSeen)) {
                network.lastSeen = a.lastSeen();
            }
            if (a.signalMin() != null && (network.signalMin == null || a.signalMin() < network.signalMin)) {
                network.signalMin = a.signalMin();
            }
            if (a.signalMax() != null && (network.signalMax == null || a.signalMax() > network.signalMax)) {
                network.signalMax = a.signalMax();
            }
            if (network.fingerprint == null) {
                network.fingerprint = a.fingerprint();
            }
        }

        Map<String, Set<String>> recorded = Maps.newHashMap();
        handle.createQuery("SELECT ssid, bssids FROM dot11_advertisement_anomaly_ssids WHERE anomaly_id = :anomaly_id")
                .bind("anomaly_id", anomaly.id())
                .map((rs, ctx) -> recorded.put(rs.getString("ssid"), rs.getArray("bssids") == null
                        ? new TreeSet<>() : new TreeSet<>(List.of((String[]) rs.getArray("bssids").getArray()))))
                .list();

        // A value that can be missing is written as text, because a batch takes its type from the first row.
        PreparedBatch updates = handle.prepareBatch("UPDATE dot11_advertisement_anomaly_ssids SET " +
                "first_seen = LEAST(first_seen, :first_seen), last_seen = GREATEST(last_seen, :last_seen), " +
                "beacon_frames = beacon_frames + :beacon_frames, " +
                "proberesp_frames = proberesp_frames + :proberesp_frames, bssids = :bssids, " +
                "signal_strength_min = LEAST(signal_strength_min, CAST(NULLIF(:signal_min, '') AS integer)), " +
                "signal_strength_max = GREATEST(signal_strength_max, CAST(NULLIF(:signal_max, '') AS integer)) " +
                "WHERE anomaly_id = :anomaly_id AND ssid = :ssid");

        int held = recorded.values().stream().mapToInt(Set::size).sum();

        Map<String, DateTime> added = Maps.newLinkedHashMap();
        for (Map.Entry<String, Network> entry : networks.entrySet()) {
            Network network = entry.getValue();
            Set<String> known = recorded.get(entry.getKey());

            if (known == null) {
                if (recorded.size() + added.size() < AdvertisementAnomalyDetector.MAX_SSIDS) {
                    added.put(entry.getKey(), network.firstSeen);
                }
                continue;
            }

            for (String bssid : network.bssids) {
                if ((known.size() < MAX_BSSIDS_PER_NETWORK || held < MAX_BSSIDS) && known.add(bssid)) {
                    held++;
                }
            }

            updates.bind("anomaly_id", anomaly.id())
                    .bind("ssid", entry.getKey())
                    .bind("first_seen", network.firstSeen)
                    .bind("last_seen", network.lastSeen)
                    .bind("beacon_frames", network.beaconFrames)
                    .bind("proberesp_frames", network.probeResponseFrames)
                    .bind("bssids", known.toArray(new String[0]))
                    .bind("signal_min", network.signalMin == null ? "" : String.valueOf(network.signalMin))
                    .bind("signal_max", network.signalMax == null ? "" : String.valueOf(network.signalMax))
                    .add();
        }

        if (updates.size() > 0) {
            updates.execute();
        }

        if (added.isEmpty()) {
            return;
        }

        Map<String, AdvertisementAnomalyDetector.Requests> requests =
                AdvertisementAnomalyDetector.findRequests(handle, tapUuid, null, added);

        PreparedBatch inserts = handle.prepareBatch("INSERT INTO dot11_advertisement_anomaly_ssids(anomaly_id, " +
                "ssid, first_seen, last_seen, beacon_frames, proberesp_frames, first_advertised, requested_by, " +
                "requested_by_count, bssids, fingerprint, signal_strength_min, signal_strength_max) " +
                "VALUES(:anomaly_id, :ssid, :first_seen, :last_seen, :beacon_frames, :proberesp_frames, " +
                ":first_seen, string_to_array(:requested_by, ','), :requested_by_count, :bssids, " +
                "NULLIF(:fingerprint, ''), CAST(NULLIF(:signal_min, '') AS integer), " +
                "CAST(NULLIF(:signal_max, '') AS integer)) " +
                "ON CONFLICT (anomaly_id, ssid) DO NOTHING");

        for (String ssid : added.keySet()) {
            Network network = networks.get(ssid);
            AdvertisementAnomalyDetector.Requests requested = requests.getOrDefault(ssid,
                    new AdvertisementAnomalyDetector.Requests(List.of(), 0));

            List<String> kept = Lists.newArrayList();
            for (String bssid : network.bssids) {
                if (kept.size() < MAX_BSSIDS_PER_NETWORK || held < MAX_BSSIDS) {
                    kept.add(bssid);
                    held++;
                }
            }

            inserts.bind("anomaly_id", anomaly.id())
                    .bind("ssid", ssid)
                    .bind("first_seen", network.firstSeen)
                    .bind("last_seen", network.lastSeen)
                    .bind("beacon_frames", network.beaconFrames)
                    .bind("proberesp_frames", network.probeResponseFrames)
                    .bind("requested_by", String.join(",", requested.clients()))
                    .bind("requested_by_count", requested.count())
                    .bind("bssids", kept.toArray(new String[0]))
                    .bind("fingerprint", network.fingerprint == null ? "" : network.fingerprint)
                    .bind("signal_min", network.signalMin == null ? "" : String.valueOf(network.signalMin))
                    .bind("signal_max", network.signalMax == null ? "" : String.valueOf(network.signalMax))
                    .add();
        }

        inserts.execute();
    }

    // Frames to a client alone say nothing: anyone can send them.
    private void storeClients(Handle handle, Active anomaly, UUID tapUuid, List<Advertisement> advertisements,
                              DateTime countedFrom, DateTime until) {
        Map<String, Set<String>> ssidsOf = Maps.newHashMap();
        for (Advertisement a : advertisements) {
            ssidsOf.computeIfAbsent(a.bssid(), bssid -> new TreeSet<>()).add(a.ssid());
        }

        String[] bssids = ssidsOf.keySet().toArray(new String[0]);
        Map<String, ClientActivity> activity = Maps.newHashMap();

        String[] recordedClients = handle.createQuery("SELECT client_mac " +
                        "FROM dot11_advertisement_anomaly_clients WHERE anomaly_id = :anomaly_id")
                .bind("anomaly_id", anomaly.id())
                .mapTo(String.class)
                .list()
                .toArray(new String[0]);
        Set<String> recorded = Sets.newHashSet(recordedClients);

        /*
         * The sender of a swarm decides how many addresses it answers, so the clients are added up and cut in the
         * database: those the anomaly has already, then those with the most frames. A swarm that fills more reports
         * than are read here has its clients taken from a part of them.
         *
         * The reports are selected before the destinations are taken apart, or the planner expects too many rows.
         */
        int limit = recorded.size() + AdvertisementAnomalyDetector.MAX_CLIENTS;

        handle.createQuery("SELECT destination.key AS client_mac, " +
                        "SUM(CAST(destination.value AS bigint)) AS frames, MIN(reports.created_at) AS first_seen, " +
                        "MAX(reports.created_at) AS last_seen, (ARRAY_AGG(DISTINCT reports.ssid " +
                        "ORDER BY reports.ssid))[1 : " + AdvertisementAnomalyDetector.MAX_ANSWERED_SSIDS + "] AS ssids " +
                        "FROM (SELECT bssids.bssid, ssids.ssid, " +
                        "ssids.created_at, ssids.proberesp_destinations FROM dot11_bssids AS bssids " +
                        "JOIN dot11_ssids AS ssids ON ssids.bssid_id = bssids.id " +
                        "WHERE bssids.tap_uuid = :tap_uuid AND bssids.bssid = ANY(CAST(:bssids AS text[])) " +
                        "AND bssids.created_at >= :counted_from AND bssids.created_at < :until " +
                        "AND jsonb_typeof(ssids.proberesp_destinations) = 'object' LIMIT :reports) AS reports " +
                        "CROSS JOIN LATERAL jsonb_each_text(reports.proberesp_destinations) AS destination " +
                        "WHERE destination.key <> reports.bssid GROUP BY destination.key " +
                        "ORDER BY (destination.key = ANY(CAST(:recorded AS text[]))) DESC, frames DESC, " +
                        "client_mac ASC LIMIT :limit")
                .bind("tap_uuid", tapUuid)
                .bind("bssids", bssids)
                .bind("counted_from", countedFrom)
                .bind("until", until)
                .bind("reports", MAX_CLIENT_REPORTS)
                .bind("recorded", recordedClients)
                .bind("limit", limit)
                .map((rs, ctx) -> {
                    ClientActivity client = activity.computeIfAbsent(rs.getString("client_mac"),
                            mac -> new ClientActivity());
                    client.answeredFrames += rs.getLong("frames");
                    client.answeredSsids.addAll(List.of((String[]) rs.getArray("ssids").getArray()));
                    client.seen(new DateTime(rs.getTimestamp("first_seen")), new DateTime(rs.getTimestamp("last_seen")));

                    return true;
                })
                .list();

        handle.createQuery("SELECT transmitter AS client_mac, SUM(frame_count) AS frames, " +
                        "MIN(created_at) AS first_seen, MAX(created_at) AS last_seen, " +
                        "(ARRAY_AGG(DISTINCT bssid ORDER BY bssid))[1 : " + MAX_CONNECTED_SSIDS + "] AS bssids " +
                        "FROM dot11_connection_frames " +
                        "WHERE tap_uuid = :tap_uuid AND bssid = ANY(CAST(:bssids AS text[])) " +
                        "AND created_at >= :counted_from AND created_at < :until AND transmitter <> bssid " +
                        "GROUP BY transmitter ORDER BY (transmitter = ANY(CAST(:recorded AS text[]))) DESC, " +
                        "frames DESC, client_mac ASC LIMIT :limit")
                .bind("tap_uuid", tapUuid)
                .bind("bssids", bssids)
                .bind("counted_from", countedFrom)
                .bind("until", until)
                .bind("recorded", recordedClients)
                .bind("limit", limit)
                .map((rs, ctx) -> {
                    ClientActivity client = activity.computeIfAbsent(rs.getString("client_mac"),
                            mac -> new ClientActivity());
                    client.connectionFrames += rs.getLong("frames");
                    for (String bssid : (String[]) rs.getArray("bssids").getArray()) {
                        client.connectedSsids.addAll(ssidsOf.getOrDefault(bssid, Set.of()));
                    }
                    client.seen(new DateTime(rs.getTimestamp("first_seen")), new DateTime(rs.getTimestamp("last_seen")));

                    return true;
                })
                .list();

        handle.createQuery("SELECT clients.client_mac, SUM(clients.tx_frames) AS tx_frames, " +
                        "SUM(clients.rx_frames) AS rx_frames, MIN(bssids.created_at) AS first_seen, " +
                        "MAX(bssids.created_at) AS last_seen, (ARRAY_AGG(DISTINCT bssids.bssid ORDER BY bssids.bssid) " +
                        "FILTER (WHERE clients.tx_frames > 0))[1 : " + MAX_CONNECTED_SSIDS + "] AS bssids " +
                        "FROM dot11_bssids AS bssids " +
                        "JOIN dot11_bssid_clients AS clients ON clients.bssid_id = bssids.id " +
                        "WHERE bssids.tap_uuid = :tap_uuid AND bssids.bssid = ANY(CAST(:bssids AS text[])) " +
                        "AND bssids.created_at >= :counted_from AND bssids.created_at < :until " +
                        "AND clients.client_mac <> bssids.bssid AND (clients.tx_frames > 0 " +
                        "OR clients.client_mac = ANY(CAST(:known AS text[]))) GROUP BY clients.client_mac " +
                        "ORDER BY (clients.client_mac = ANY(CAST(:recorded AS text[]))) DESC, tx_frames DESC, " +
                        "client_mac ASC LIMIT :limit")
                .bind("tap_uuid", tapUuid)
                .bind("bssids", bssids)
                .bind("counted_from", countedFrom)
                .bind("until", until)
                .bind("known", Sets.union(recorded, activity.keySet()).toArray(new String[0]))
                .bind("recorded", recordedClients)
                .bind("limit", limit)
                .map((rs, ctx) -> {
                    String mac = rs.getString("client_mac");
                    if (rs.getLong("tx_frames") == 0 && !activity.containsKey(mac)) {
                        return false;
                    }

                    ClientActivity client = activity.computeIfAbsent(mac, m -> new ClientActivity());
                    client.txFrames += rs.getLong("tx_frames");
                    client.rxFrames += rs.getLong("rx_frames");
                    if (rs.getArray("bssids") != null) {
                        for (String bssid : (String[]) rs.getArray("bssids").getArray()) {
                            client.connectedSsids.addAll(ssidsOf.getOrDefault(bssid, Set.of()));
                        }
                    }
                    client.seen(new DateTime(rs.getTimestamp("first_seen")), new DateTime(rs.getTimestamp("last_seen")));

                    return true;
                })
                .list();

        if (activity.isEmpty()) {
            return;
        }

        List<Map.Entry<String, ClientActivity>> ordered = Lists.newArrayList(activity.entrySet());
        ordered.sort(Comparator.<Map.Entry<String, ClientActivity>, Boolean>comparing(e -> !e.getValue().connected())
                .thenComparing(e -> -e.getValue().connectionFrames)
                .thenComparing(e -> -e.getValue().answeredFrames)
                .thenComparing(Map.Entry::getKey));

        String table = "dot11_advertisement_anomaly_clients";
        PreparedBatch upserts = handle.prepareBatch("INSERT INTO " + table + "(anomaly_id, client_mac, " +
                "answered_frames, answered_ssids, tx_frames, rx_frames, connection_frames, connected_ssids, " +
                "first_seen, last_seen) VALUES(:anomaly_id, :client_mac, :answered_frames, :answered_ssids, " +
                ":tx_frames, :rx_frames, :connection_frames, :connected_ssids, :first_seen, :last_seen) " +
                "ON CONFLICT (anomaly_id, client_mac) DO UPDATE SET " +
                "answered_frames = " + table + ".answered_frames + EXCLUDED.answered_frames, " +
                "answered_ssids = (ARRAY(SELECT DISTINCT ssid FROM unnest(" + table + ".answered_ssids " +
                "|| EXCLUDED.answered_ssids) AS ssid ORDER BY ssid))" +
                "[1 : " + AdvertisementAnomalyDetector.MAX_ANSWERED_SSIDS + "], " +
                "tx_frames = " + table + ".tx_frames + EXCLUDED.tx_frames, " +
                "rx_frames = " + table + ".rx_frames + EXCLUDED.rx_frames, " +
                "connection_frames = " + table + ".connection_frames + EXCLUDED.connection_frames, " +
                "connected_ssids = (ARRAY(SELECT DISTINCT ssid FROM unnest(" + table + ".connected_ssids " +
                "|| EXCLUDED.connected_ssids) AS ssid ORDER BY ssid))[1 : " + MAX_CONNECTED_SSIDS + "], " +
                "first_seen = LEAST(" + table + ".first_seen, EXCLUDED.first_seen), " +
                "last_seen = GREATEST(" + table + ".last_seen, EXCLUDED.last_seen)");

        int added = 0;
        for (Map.Entry<String, ClientActivity> entry : ordered) {
            if (!recorded.contains(entry.getKey())) {
                if (recorded.size() + added >= AdvertisementAnomalyDetector.MAX_CLIENTS) {
                    continue;
                }

                added++;
            }

            ClientActivity client = entry.getValue();
            upserts.bind("anomaly_id", anomaly.id())
                    .bind("client_mac", entry.getKey())
                    .bind("answered_frames", client.answeredFrames)
                    .bind("answered_ssids", client.answeredSsids.stream()
                            .limit(AdvertisementAnomalyDetector.MAX_ANSWERED_SSIDS).toArray(String[]::new))
                    .bind("tx_frames", client.txFrames)
                    .bind("rx_frames", client.rxFrames)
                    .bind("connection_frames", client.connectionFrames)
                    .bind("connected_ssids", client.connectedSsids.stream().limit(MAX_CONNECTED_SSIDS)
                            .toArray(String[]::new))
                    .bind("first_seen", client.firstSeen)
                    .bind("last_seen", client.lastSeen)
                    .add();
        }

        if (upserts.size() > 0) {
            upserts.execute();
        }
    }

    // One alert per location, however many of its taps record the swarm.
    private void raiseAlert(Tap tap, UUID anomalyUuid, UUID organizationId, UUID tenantId) {
        AdvertisementAnomalyType type = AdvertisementAnomalyType.BEACON_SWARM;

        Map<String, String> attributes = Maps.newHashMap();
        attributes.put("anomaly_type", type.name());
        attributes.put("anomaly_title", type.getTitle());
        attributes.put("anomaly_uuid", anomalyUuid.toString());
        attributes.put("tap_id", tap.uuid().toString());
        attributes.put("tap_name", tap.name());

        nzyme.getDetectionAlertService().raiseAlert(
                organizationId,
                tenantId,
                null,
                AlertOrigin.tap(tap.uuid()),
                DetectionType.DOT11_ADVERTISEMENT_ANOMALIES,
                Subsystem.DOT11,
                "Advertisement anomaly \"" + type.getTitle() + "\"",
                attributes,
                Set.of("anomaly_type")
        );
    }

}
