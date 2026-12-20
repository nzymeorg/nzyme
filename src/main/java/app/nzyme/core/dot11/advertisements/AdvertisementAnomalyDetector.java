package app.nzyme.core.dot11.advertisements;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.detection.alerts.AlertOrigin;
import app.nzyme.core.detection.alerts.DetectionType;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.util.MetricNames;
import app.nzyme.plugin.Subsystem;
import com.codahale.metrics.Timer;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.joda.time.DateTime;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 * Taps count the names they recorded per BSSID over the last 15 minutes and report that number, so only the few
 * BSSIDs a tap counted two or more names for are looked at here. Whether that is an anomaly is decided by the names
 * the tap reported in the window, as the node stores them.
 */
public class AdvertisementAnomalyDetector {

    private static final Logger LOG = LogManager.getLogger(AdvertisementAnomalyDetector.class);

    public static final String REPLAY_NAME = "dot11_advertisement_anomalies";

    public static final int WINDOW_MINUTES = 15;
    public static final int MERGE_GAP_MINUTES = 15;

    public static final int MAX_SSIDS = 512;
    public static final int MAX_CLIENTS = 256;
    public static final int MAX_BSSIDS = 1024;
    public static final int MAX_REQUESTING_CLIENTS = 10;
    public static final int MAX_ANSWERED_SSIDS = 16;
    public static final int MAX_NEW_ANOMALIES_PER_RUN = 200;
    public static final int MAX_NEW_BSSIDS_PER_RUN = BeaconSwarmDetector.MAX_NEW_BSSIDS_PER_RUN;

    static final int MAX_SAMPLE_SSIDS = 5;
    private static final int REQUEST_LOOKBACK_MINUTES = 60;
    private static final int CANDIDATES_PER_TAP = 50;

    private static final int STATEMENT_TIMEOUT_MS = 20000;
    private static final long TENANT_BUDGET_MS = 10000;

    private static final String SAVEPOINT = "bssid";

    private final NzymeNode nzyme;
    private final BeaconSwarmDetector swarms;
    private final Timer runTimer;

    public AdvertisementAnomalyDetector(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.swarms = new BeaconSwarmDetector(nzyme);
        this.runTimer = nzyme.getMetrics().timer(MetricNames.DOT11_ADVERTISEMENT_ANOMALY_DETECTION_RUN_TIMER);
    }

    private record Candidate(UUID tapUuid, String bssid) { }

    private record Active(long id, UUID uuid, DateTime firstSeen, DateTime evaluatedUntil) { }

    private record Name(String ssid, DateTime firstSeen, DateTime lastSeen, long beaconFrames,
                        long probeResponseFrames) { }

    record Requests(List<String> clients, int count) { }

    private static final class ClientActivity {
        private long answeredFrames;
        private long txFrames;
        private long rxFrames;
        private DateTime firstSeen;
        private DateTime lastSeen;
        private final Set<String> answeredSsids = new TreeSet<>();

        private void seen(DateTime first, DateTime last) {
            if (firstSeen == null || first.isBefore(firstSeen)) {
                firstSeen = first;
            }
            if (lastSeen == null || last.isAfter(lastSeen)) {
                lastSeen = last;
            }
        }
    }

    // Answers false if another node was at it.
    public boolean runForTenant(UUID organizationId, UUID tenantId, @Nullable DateTime moment,
                                @Nullable Set<UUID> onlyTaps) {
        AdvertisementDetectionConfiguration config = nzyme.getDot11().advertisementAnomalies()
                .getConfiguration(organizationId, tenantId);

        if (!config.multipleSsidsEnabled() && !config.beaconSwarmEnabled()) {
            return true;
        }

        Map<UUID, Tap> taps = Maps.newHashMap();
        for (Tap tap : nzyme.getTapManager().findAllTapsOfTenant(organizationId, tenantId)) {
            if (onlyTaps == null || onlyTaps.contains(tap.uuid())) {
                taps.put(tap.uuid(), tap);
            }
        }

        if (taps.isEmpty()) {
            return true;
        }

        DateTime until = moment == null ? DateTime.now() : moment;
        DateTime from = until.minusMinutes(WINDOW_MINUTES);

        try (Timer.Context ignored = runTimer.time()) {
            return nzyme.getDatabase().inTransaction(handle -> {
                boolean locked = handle.createQuery("SELECT pg_try_advisory_xact_lock(hashtext(:key))")
                        .bind("key", "dot11_advertisement_anomalies:" + organizationId + ":" + tenantId)
                        .mapTo(Boolean.class)
                        .one();

                if (!locked) {
                    LOG.debug("Advertisement anomaly detection for tenant [{}/{}] is running on another node. " +
                            "Skipping.", organizationId, tenantId);
                    return false;
                }

                handle.execute("SET LOCAL statement_timeout = " + STATEMENT_TIMEOUT_MS);

                int[] created = new int[]{0};
                AdvertisementExclusions.Enabled exclusions = nzyme.getDot11().advertisementExclusions()
                        .findEnabled(handle, organizationId, tenantId);

                if (config.multipleSsidsEnabled()) {
                    evaluate(handle, findCandidates(handle, taps.keySet(), from, until), taps, from, until, config,
                            exclusions, organizationId, tenantId, created);
                }

                if (config.beaconSwarmEnabled()) {
                    swarms.evaluate(handle, taps, from, until, config, exclusions, organizationId, tenantId, created);
                }

                return true;
            });
        }
    }

    // A sender in radio range decides how many BSSIDs with several names a tap records, so no tap gets more places
    // than another.
    private List<Candidate> findCandidates(Handle handle, Set<UUID> taps, DateTime from, DateTime until) {
        return handle.createQuery("SELECT tap_uuid, bssid FROM (SELECT tap_uuid, bssid, " +
                        "MAX(recent_ssid_count) AS recent, ROW_NUMBER() OVER (PARTITION BY tap_uuid " +
                        "ORDER BY MAX(recent_ssid_count) DESC, bssid ASC) AS place " +
                        "FROM dot11_bssids WHERE tap_uuid IN (<taps>) AND created_at >= :from " +
                        "AND created_at < :until AND recent_ssid_count >= 2 GROUP BY tap_uuid, bssid) AS counted " +
                        "WHERE place <= :per_tap ORDER BY place ASC, recent DESC, tap_uuid ASC, bssid ASC")
                .bindList("taps", taps)
                .bind("from", from)
                .bind("until", until)
                .bind("per_tap", CANDIDATES_PER_TAP)
                .map((rs, ctx) -> new Candidate(UUID.fromString(rs.getString("tap_uuid")), rs.getString("bssid")))
                .list();
    }

    private void evaluate(Handle handle,
                          List<Candidate> candidates,
                          Map<UUID, Tap> taps,
                          DateTime from,
                          DateTime until,
                          AdvertisementDetectionConfiguration config,
                          AdvertisementExclusions.Enabled exclusions,
                          UUID organizationId,
                          UUID tenantId,
                          int[] created) {
        long deadline = System.currentTimeMillis() + TENANT_BUDGET_MS;
        int notRecorded = 0;
        int evaluated = 0;

        Map<UUID, Long> perTap = candidates.stream().collect(Collectors.groupingBy(Candidate::tapUuid, Collectors.counting()));
        perTap.forEach((tapUuid, count) -> {
            if (count >= CANDIDATES_PER_TAP) {
                LOG.warn("Tap [{}] reported <{}> or more BSSIDs with several SSIDs. Advertisement anomaly " +
                        "detection looks at those with the most SSIDs in one run.", tapUuid, CANDIDATES_PER_TAP);
            }
        });

        for (Candidate candidate : candidates) {
            if (System.currentTimeMillis() >= deadline) {
                LOG.warn("Advertisement anomaly detection of tenant [{}/{}] looked at <{}> of <{}> BSSIDs " +
                        "with several SSIDs in its time for one run. The others wait for the next run.",
                        organizationId, tenantId, evaluated, candidates.size());
                break;
            }

            evaluated++;

            // One BSSID that cannot be evaluated must not keep the others from being evaluated.
            handle.savepoint(SAVEPOINT);
            try {
                if (!evaluate(handle, candidate, taps.get(candidate.tapUuid()), from, until, config, exclusions,
                        organizationId, tenantId, created)) {
                    notRecorded++;
                }
                handle.releaseSavepoint(SAVEPOINT);
            } catch (Exception e) {
                handle.rollbackToSavepoint(SAVEPOINT);
                LOG.error("Could not evaluate the SSIDs that tap [{}] recorded for BSSID [{}]. Skipping it in " +
                        "this run.", candidate.tapUuid(), candidate.bssid(), e);
            }
        }

        if (notRecorded > 0) {
            LOG.warn("Advertisement anomaly detection of tenant [{}/{}] recorded <{}> new anomalies in one run and " +
                    "left <{}> more unrecorded.", organizationId, tenantId, created[0], notRecorded);
        }
    }

    // Answers false if this is a new anomaly that was not recorded because the run recorded enough new ones.
    private boolean evaluate(Handle handle,
                             Candidate candidate,
                             Tap tap,
                             DateTime from,
                             DateTime until,
                             AdvertisementDetectionConfiguration config,
                             AdvertisementExclusions.Enabled exclusions,
                             UUID organizationId,
                             UUID tenantId,
                             int[] created) {
        Active active = findActive(handle, candidate, from, until);

        /*
         * Frames are added up from where the last evaluation of the anomaly ended. A window that lies before that,
         * as with reports a tap delivered late, adds no frames, but its names and times.
         */
        DateTime countedFrom = from;
        if (active != null && active.evaluatedUntil().isAfter(from)) {
            countedFrom = active.evaluatedUntil().isAfter(until) ? until : active.evaluatedUntil();
        }

        List<Name> names = findNames(handle, candidate, from, until, countedFrom);
        if (names.size() < config.multipleSsidsMinimumSsids()) {
            return true;
        }

        Long exclusion = exclusions.bssids().get(candidate.bssid());
        if (exclusion != null) {
            nzyme.getDot11().advertisementExclusions().recordMatch(handle, exclusion, until);
            return true;
        }

        DateTime firstSeen = names.stream().map(Name::firstSeen).min(Comparator.naturalOrder()).orElseThrow();
        DateTime lastSeen = names.stream().map(Name::lastSeen).max(Comparator.naturalOrder()).orElseThrow();

        if (active == null) {
            if (created[0] >= MAX_NEW_ANOMALIES_PER_RUN) {
                return false;
            }

            active = create(handle, candidate, firstSeen, lastSeen, from, config.multipleSsidsMinimumSsids());
            created[0]++;
        }

        DateTime anomalyStart = firstSeen.isBefore(active.firstSeen()) ? firstSeen : active.firstSeen();

        storeNames(handle, active, candidate, names, anomalyStart);
        storeClients(handle, active, candidate, countedFrom, until);

        long droppedFrames = handle.createQuery("SELECT COALESCE(SUM(dropped_ssid_frames), 0) FROM dot11_bssids " +
                        "WHERE bssid = :bssid AND tap_uuid = :tap_uuid AND created_at >= :counted_from " +
                        "AND created_at < :until")
                .bind("bssid", candidate.bssid())
                .bind("tap_uuid", candidate.tapUuid())
                .bind("counted_from", countedFrom)
                .bind("until", until)
                .mapTo(Long.class)
                .one();

        handle.createUpdate("UPDATE dot11_advertisement_anomalies AS anomaly SET " +
                        "first_seen = LEAST(first_seen, :first_seen), last_seen = GREATEST(last_seen, :last_seen), " +
                        "evaluated_until = GREATEST(evaluated_until, :until), peak = GREATEST(peak, :peak), " +
                        "beacon_frames = beacon_frames + :beacon_frames, " +
                        "proberesp_frames = proberesp_frames + :proberesp_frames, " +
                        "dropped_ssid_frames = dropped_ssid_frames + :dropped_ssid_frames, " +
                        "ssid_count = (SELECT COUNT(*) FROM dot11_advertisement_anomaly_ssids " +
                        "WHERE anomaly_id = anomaly.id), " +
                        "requested_ssid_count = (SELECT COUNT(*) FROM dot11_advertisement_anomaly_ssids " +
                        "WHERE anomaly_id = anomaly.id AND requested_by_count > 0), " +
                        "client_count = (SELECT COUNT(*) FROM dot11_advertisement_anomaly_clients " +
                        "WHERE anomaly_id = anomaly.id), " +
                        "sample_ssids = ARRAY(SELECT ssid FROM dot11_advertisement_anomaly_ssids " +
                        "WHERE anomaly_id = anomaly.id ORDER BY first_seen ASC, ssid ASC LIMIT :sample_ssids), " +
                        "updated_at = NOW() WHERE id = :id")
                .bind("id", active.id())
                .bind("first_seen", firstSeen)
                .bind("last_seen", lastSeen)
                .bind("until", until)
                .bind("peak", names.size())
                .bind("beacon_frames", names.stream().mapToLong(Name::beaconFrames).sum())
                .bind("proberesp_frames", names.stream().mapToLong(Name::probeResponseFrames).sum())
                .bind("dropped_ssid_frames", droppedFrames)
                .bind("sample_ssids", MAX_SAMPLE_SSIDS)
                .execute();

        if (config.alertOnMultipleSsids() && tap != null) {
            try {
                raiseAlert(tap, candidate, active.uuid(), names.size(), organizationId, tenantId);
            } catch (Exception e) {
                LOG.error("Could not raise alert for advertisement anomaly [{}].", active.uuid(), e);
            }
        }

        return true;
    }

    private List<Name> findNames(Handle handle, Candidate candidate, DateTime from, DateTime until,
                                 DateTime countedFrom) {
        return handle.createQuery("SELECT ssids.ssid, MIN(ssids.created_at) AS first_seen, " +
                        "MAX(ssids.created_at) AS last_seen, " +
                        "COALESCE(SUM(ssids.beacon_advertisements) " +
                        "FILTER (WHERE ssids.created_at >= :counted_from), 0) AS beacon_frames, " +
                        "COALESCE(SUM(ssids.proberesp_advertisements) " +
                        "FILTER (WHERE ssids.created_at >= :counted_from), 0) AS proberesp_frames " +
                        "FROM dot11_bssids AS bssids JOIN dot11_ssids AS ssids ON ssids.bssid_id = bssids.id " +
                        "WHERE bssids.bssid = :bssid AND bssids.tap_uuid = :tap_uuid " +
                        "AND bssids.created_at >= :from AND bssids.created_at < :until " +
                        "GROUP BY ssids.ssid ORDER BY first_seen ASC, ssids.ssid ASC")
                .bind("bssid", candidate.bssid())
                .bind("tap_uuid", candidate.tapUuid())
                .bind("from", from)
                .bind("until", until)
                .bind("counted_from", countedFrom)
                .map((rs, ctx) -> new Name(
                        rs.getString("ssid"),
                        new DateTime(rs.getTimestamp("first_seen")),
                        new DateTime(rs.getTimestamp("last_seen")),
                        rs.getLong("beacon_frames"),
                        rs.getLong("proberesp_frames")
                ))
                .list();
    }

    @Nullable
    private Active findActive(Handle handle, Candidate candidate, DateTime from, DateTime until) {
        return handle.createQuery("SELECT id, uuid, first_seen, evaluated_until " +
                        "FROM dot11_advertisement_anomalies WHERE tap_uuid = :tap_uuid AND bssid = :bssid " +
                        "AND anomaly_type = :anomaly_type AND last_seen >= :since AND first_seen <= :before " +
                        "ORDER BY last_seen DESC LIMIT 1")
                .bind("tap_uuid", candidate.tapUuid())
                .bind("bssid", candidate.bssid())
                .bind("anomaly_type", AdvertisementAnomalyType.MULTIPLE_SSIDS.name())
                .bind("since", from.minusMinutes(MERGE_GAP_MINUTES))
                .bind("before", until.plusMinutes(MERGE_GAP_MINUTES))
                .map((rs, ctx) -> new Active(
                        rs.getLong("id"),
                        UUID.fromString(rs.getString("uuid")),
                        new DateTime(rs.getTimestamp("first_seen")),
                        new DateTime(rs.getTimestamp("evaluated_until"))
                ))
                .findFirst()
                .orElse(null);
    }

    private Active create(Handle handle, Candidate candidate, DateTime firstSeen, DateTime lastSeen,
                          DateTime evaluatedUntil, int threshold) {
        return handle.createQuery("INSERT INTO dot11_advertisement_anomalies(tap_uuid, anomaly_type, bssid, " +
                        "first_seen, last_seen, evaluated_until, ssid_count, requested_ssid_count, client_count, " +
                        "peak, threshold, beacon_frames, proberesp_frames, dropped_ssid_frames, sample_ssids, " +
                        "created_at, updated_at) VALUES(:tap_uuid, :anomaly_type, :bssid, :first_seen, :last_seen, " +
                        ":evaluated_until, 0, 0, 0, 0, :threshold, 0, 0, 0, '{}', NOW(), NOW()) RETURNING id, uuid")
                .bind("tap_uuid", candidate.tapUuid())
                .bind("anomaly_type", AdvertisementAnomalyType.MULTIPLE_SSIDS.name())
                .bind("bssid", candidate.bssid())
                .bind("first_seen", firstSeen)
                .bind("last_seen", lastSeen)
                .bind("evaluated_until", evaluatedUntil)
                .bind("threshold", threshold)
                .map((rs, ctx) -> new Active(
                        rs.getLong("id"), UUID.fromString(rs.getString("uuid")), firstSeen, evaluatedUntil
                ))
                .one();
    }

    private void storeNames(Handle handle, Active anomaly, Candidate candidate, List<Name> names,
                            DateTime anomalyStart) {
        Set<String> recorded = Sets.newHashSet(handle.createQuery("SELECT ssid " +
                        "FROM dot11_advertisement_anomaly_ssids WHERE anomaly_id = :anomaly_id")
                .bind("anomaly_id", anomaly.id())
                .mapTo(String.class)
                .list());

        PreparedBatch updates = handle.prepareBatch("UPDATE dot11_advertisement_anomaly_ssids SET " +
                "first_seen = LEAST(first_seen, :first_seen), last_seen = GREATEST(last_seen, :last_seen), " +
                "beacon_frames = beacon_frames + :beacon_frames, " +
                "proberesp_frames = proberesp_frames + :proberesp_frames " +
                "WHERE anomaly_id = :anomaly_id AND ssid = :ssid");

        List<Name> added = Lists.newArrayList();
        for (Name name : names) {
            if (recorded.contains(name.ssid())) {
                updates.bind("anomaly_id", anomaly.id())
                        .bind("ssid", name.ssid())
                        .bind("first_seen", name.firstSeen())
                        .bind("last_seen", name.lastSeen())
                        .bind("beacon_frames", name.beaconFrames())
                        .bind("proberesp_frames", name.probeResponseFrames())
                        .add();
            } else if (recorded.size() + added.size() < MAX_SSIDS) {
                added.add(name);
            }
        }

        if (updates.size() > 0) {
            updates.execute();
        }

        if (added.isEmpty()) {
            return;
        }

        String[] addedSsids = added.stream().map(Name::ssid).toArray(String[]::new);
        Map<String, DateTime> firstAdvertised = findFirstAdvertised(handle, candidate, addedSsids);

        /*
         * Who asked for a name is only looked up for names the BSSID began to advertise with the anomaly.
         * A name it has advertised for longer is its own, or that of the device whose address is used.
         */
        Map<String, DateTime> appeared = Maps.newHashMap();
        for (Name name : added) {
            DateTime first = firstAdvertised.getOrDefault(name.ssid(), name.firstSeen());
            if (!first.isBefore(anomalyStart.minusMinutes(WINDOW_MINUTES))) {
                appeared.put(name.ssid(), first);
            }
        }

        Map<String, Requests> requests = findRequests(handle, candidate.tapUuid(), candidate.bssid(), appeared);

        // A batch takes the type of every value from its first row, so the addresses are text in all of them.
        PreparedBatch inserts = handle.prepareBatch("INSERT INTO dot11_advertisement_anomaly_ssids(anomaly_id, " +
                "ssid, first_seen, last_seen, beacon_frames, proberesp_frames, first_advertised, requested_by, " +
                "requested_by_count) VALUES(:anomaly_id, :ssid, :first_seen, :last_seen, :beacon_frames, " +
                ":proberesp_frames, :first_advertised, string_to_array(:requested_by, ','), :requested_by_count) " +
                "ON CONFLICT (anomaly_id, ssid) DO NOTHING");

        for (Name name : added) {
            Requests requested = appeared.containsKey(name.ssid())
                    ? requests.getOrDefault(name.ssid(), new Requests(List.of(), 0)) : null;

            inserts.bind("anomaly_id", anomaly.id())
                    .bind("ssid", name.ssid())
                    .bind("first_seen", name.firstSeen())
                    .bind("last_seen", name.lastSeen())
                    .bind("beacon_frames", name.beaconFrames())
                    .bind("proberesp_frames", name.probeResponseFrames())
                    .bind("first_advertised", firstAdvertised.getOrDefault(name.ssid(), name.firstSeen()))
                    .bind("requested_by", requested == null ? null : String.join(",", requested.clients()))
                    .bind("requested_by_count", requested == null ? null : requested.count())
                    .add();
        }

        inserts.execute();
    }

    private Map<String, DateTime> findFirstAdvertised(Handle handle, Candidate candidate, String[] ssids) {
        Map<String, DateTime> firstAdvertised = Maps.newHashMap();

        handle.createQuery("SELECT names.ssid, (SELECT MIN(ssids.created_at) FROM dot11_ssids AS ssids " +
                        "WHERE ssids.tap_uuid = :tap_uuid AND ssids.bssid = :bssid AND ssids.ssid = names.ssid) " +
                        "AS first_advertised FROM unnest(CAST(:ssids AS text[])) AS names(ssid)")
                .bind("tap_uuid", candidate.tapUuid())
                .bind("bssid", candidate.bssid())
                .bind("ssids", ssids)
                .map((rs, ctx) -> {
                    if (rs.getTimestamp("first_advertised") != null) {
                        firstAdvertised.put(rs.getString("ssid"), new DateTime(rs.getTimestamp("first_advertised")));
                    }

                    return true;
                })
                .list();

        return firstAdvertised;
    }

    // A request and its answer are in the same report, so the time of that report counts.
    static Map<String, Requests> findRequests(Handle handle, UUID tapUuid, @Nullable String bssid,
                                              Map<String, DateTime> appeared) {
        Map<String, Requests> requests = Maps.newHashMap();
        if (appeared.isEmpty()) {
            return requests;
        }

        List<String> ssids = Lists.newArrayList(appeared.keySet());
        Long[] firstAdvertised = ssids.stream().map(ssid -> appeared.get(ssid).getMillis()).toArray(Long[]::new);
        DateTime earliest = appeared.values().stream().min(Comparator.naturalOrder()).orElseThrow();
        DateTime latest = appeared.values().stream().max(Comparator.naturalOrder()).orElseThrow();

        Map<String, List<String>> clients = Maps.newHashMap();
        Map<String, Integer> counts = Maps.newHashMap();
        handle.createQuery("WITH names AS (SELECT name.ssid, to_timestamp(name.millis / 1000) " +
                        "+ (name.millis % 1000) * interval '1 millisecond' AS first_advertised " +
                        "FROM unnest(CAST(:ssids AS text[]), CAST(:first_advertised AS bigint[])) " +
                        "AS name(ssid, millis)) " +
                        "SELECT ssid, client_mac, requesters FROM (SELECT names.ssid, clients.client_mac, " +
                        "ROW_NUMBER() OVER (PARTITION BY names.ssid ORDER BY MIN(clients.created_at) ASC, " +
                        "clients.client_mac ASC) AS place, COUNT(*) OVER (PARTITION BY names.ssid) AS requesters " +
                        "FROM dot11_clients AS clients " +
                        "JOIN dot11_client_probereq_ssids AS requests ON requests.client_id = clients.id " +
                        "JOIN names ON names.ssid = requests.ssid " +
                        "AND clients.created_at <= names.first_advertised " +
                        "AND clients.created_at >= names.first_advertised - make_interval(mins => :lookback) " +
                        "WHERE clients.tap_uuid = :tap_uuid AND clients.created_at >= :from " +
                        "AND clients.created_at <= :to AND clients.client_mac <> :bssid " +
                        "GROUP BY names.ssid, clients.client_mac) AS asked WHERE place <= :per_ssid " +
                        "ORDER BY ssid ASC, place ASC")
                .bind("ssids", ssids.toArray(new String[0]))
                .bind("first_advertised", firstAdvertised)
                .bind("lookback", REQUEST_LOOKBACK_MINUTES)
                .bind("tap_uuid", tapUuid)
                .bind("bssid", bssid == null ? "" : bssid)
                .bind("from", earliest.minusMinutes(REQUEST_LOOKBACK_MINUTES))
                .bind("to", latest)
                .bind("per_ssid", MAX_REQUESTING_CLIENTS)
                .map((rs, ctx) -> {
                    counts.put(rs.getString("ssid"), rs.getInt("requesters"));
                    return clients.computeIfAbsent(rs.getString("ssid"), ssid -> Lists.newArrayList())
                            .add(rs.getString("client_mac"));
                })
                .list();

        clients.forEach((ssid, macs) -> requests.put(ssid, new Requests(macs, counts.get(ssid))));

        return requests;
    }

    // Frames to a client alone say nothing: anyone can send them.
    private void storeClients(Handle handle, Active anomaly, Candidate candidate, DateTime countedFrom,
                              DateTime until) {
        Map<String, ClientActivity> activity = Maps.newHashMap();

        // The reports are selected before the destinations are taken apart, or the planner expects too many rows.
        handle.createQuery("SELECT destination.key AS client_mac, reports.ssid, " +
                        "SUM(CAST(destination.value AS bigint)) AS frames, MIN(reports.created_at) AS first_seen, " +
                        "MAX(reports.created_at) AS last_seen FROM (SELECT ssids.ssid, ssids.created_at, " +
                        "ssids.proberesp_destinations FROM dot11_bssids AS bssids " +
                        "JOIN dot11_ssids AS ssids ON ssids.bssid_id = bssids.id " +
                        "WHERE bssids.bssid = :bssid AND bssids.tap_uuid = :tap_uuid " +
                        "AND bssids.created_at >= :counted_from AND bssids.created_at < :until " +
                        "AND jsonb_typeof(ssids.proberesp_destinations) = 'object' OFFSET 0) AS reports " +
                        "CROSS JOIN LATERAL jsonb_each_text(reports.proberesp_destinations) AS destination " +
                        "WHERE destination.key <> :bssid GROUP BY destination.key, reports.ssid")
                .bind("bssid", candidate.bssid())
                .bind("tap_uuid", candidate.tapUuid())
                .bind("counted_from", countedFrom)
                .bind("until", until)
                .map((rs, ctx) -> {
                    ClientActivity client = activity.computeIfAbsent(rs.getString("client_mac"),
                            mac -> new ClientActivity());
                    client.answeredFrames += rs.getLong("frames");
                    client.answeredSsids.add(rs.getString("ssid"));
                    client.seen(new DateTime(rs.getTimestamp("first_seen")), new DateTime(rs.getTimestamp("last_seen")));

                    return true;
                })
                .list();

        handle.createQuery("SELECT clients.client_mac, SUM(clients.tx_frames) AS tx_frames, " +
                        "SUM(clients.rx_frames) AS rx_frames, MIN(bssids.created_at) AS first_seen, " +
                        "MAX(bssids.created_at) AS last_seen FROM dot11_bssids AS bssids " +
                        "JOIN dot11_bssid_clients AS clients ON clients.bssid_id = bssids.id " +
                        "WHERE bssids.bssid = :bssid AND bssids.tap_uuid = :tap_uuid " +
                        "AND bssids.created_at >= :counted_from AND bssids.created_at < :until " +
                        "AND clients.client_mac <> :bssid GROUP BY clients.client_mac")
                .bind("bssid", candidate.bssid())
                .bind("tap_uuid", candidate.tapUuid())
                .bind("counted_from", countedFrom)
                .bind("until", until)
                .map((rs, ctx) -> {
                    String mac = rs.getString("client_mac");
                    if (rs.getLong("tx_frames") == 0 && !activity.containsKey(mac)) {
                        return false;
                    }

                    ClientActivity client = activity.computeIfAbsent(mac, m -> new ClientActivity());
                    client.txFrames += rs.getLong("tx_frames");
                    client.rxFrames += rs.getLong("rx_frames");
                    client.seen(new DateTime(rs.getTimestamp("first_seen")), new DateTime(rs.getTimestamp("last_seen")));

                    return true;
                })
                .list();

        if (activity.isEmpty()) {
            return;
        }

        Set<String> recorded = Sets.newHashSet(handle.createQuery("SELECT client_mac " +
                        "FROM dot11_advertisement_anomaly_clients WHERE anomaly_id = :anomaly_id")
                .bind("anomaly_id", anomaly.id())
                .mapTo(String.class)
                .list());

        List<Map.Entry<String, ClientActivity>> ordered = Lists.newArrayList(activity.entrySet());
        ordered.sort(Comparator.<Map.Entry<String, ClientActivity>, Boolean>comparing(e -> e.getValue().txFrames == 0)
                .thenComparing(e -> -e.getValue().answeredFrames)
                .thenComparing(Map.Entry::getKey));

        PreparedBatch upserts = handle.prepareBatch("INSERT INTO dot11_advertisement_anomaly_clients(anomaly_id, " +
                "client_mac, answered_frames, answered_ssids, tx_frames, rx_frames, first_seen, last_seen) " +
                "VALUES(:anomaly_id, :client_mac, :answered_frames, :answered_ssids, :tx_frames, :rx_frames, " +
                ":first_seen, :last_seen) ON CONFLICT (anomaly_id, client_mac) DO UPDATE SET " +
                "answered_frames = dot11_advertisement_anomaly_clients.answered_frames + EXCLUDED.answered_frames, " +
                "answered_ssids = (ARRAY(SELECT DISTINCT ssid FROM unnest(" +
                "dot11_advertisement_anomaly_clients.answered_ssids || EXCLUDED.answered_ssids) AS ssid " +
                "ORDER BY ssid))[1 : " + MAX_ANSWERED_SSIDS + "], " +
                "tx_frames = dot11_advertisement_anomaly_clients.tx_frames + EXCLUDED.tx_frames, " +
                "rx_frames = dot11_advertisement_anomaly_clients.rx_frames + EXCLUDED.rx_frames, " +
                "first_seen = LEAST(dot11_advertisement_anomaly_clients.first_seen, EXCLUDED.first_seen), " +
                "last_seen = GREATEST(dot11_advertisement_anomaly_clients.last_seen, EXCLUDED.last_seen)");

        int added = 0;
        for (Map.Entry<String, ClientActivity> entry : ordered) {
            if (!recorded.contains(entry.getKey())) {
                if (recorded.size() + added >= MAX_CLIENTS) {
                    continue;
                }

                added++;
            }

            ClientActivity client = entry.getValue();
            upserts.bind("anomaly_id", anomaly.id())
                    .bind("client_mac", entry.getKey())
                    .bind("answered_frames", client.answeredFrames)
                    .bind("answered_ssids", client.answeredSsids.stream().limit(MAX_ANSWERED_SSIDS)
                            .toArray(String[]::new))
                    .bind("tx_frames", client.txFrames)
                    .bind("rx_frames", client.rxFrames)
                    .bind("first_seen", client.firstSeen)
                    .bind("last_seen", client.lastSeen)
                    .add();
        }

        if (upserts.size() > 0) {
            upserts.execute();
        }
    }

    private void raiseAlert(Tap tap, Candidate candidate, UUID anomalyUuid, int ssids, UUID organizationId,
                            UUID tenantId) {
        AdvertisementAnomalyType type = AdvertisementAnomalyType.MULTIPLE_SSIDS;

        Map<String, String> attributes = Maps.newHashMap();
        attributes.put("bssid", candidate.bssid());
        attributes.put("anomaly_type", type.name());
        attributes.put("anomaly_title", type.getTitle());
        attributes.put("anomaly_uuid", anomalyUuid.toString());
        attributes.put("tap_id", tap.uuid().toString());
        attributes.put("tap_name", tap.name());
        attributes.put("ssid_count", String.valueOf(ssids));

        nzyme.getDetectionAlertService().raiseAlert(
                organizationId,
                tenantId,
                null,
                AlertOrigin.tap(tap.uuid()),
                DetectionType.DOT11_ADVERTISEMENT_ANOMALIES,
                Subsystem.DOT11,
                "Advertisement anomaly \"" + type.getTitle() + "\" for BSSID \"" + candidate.bssid() + "\"",
                attributes,
                Set.of("bssid", "anomaly_type")
        );
    }

}
