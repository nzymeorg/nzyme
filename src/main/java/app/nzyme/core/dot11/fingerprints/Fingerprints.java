package app.nzyme.core.dot11.fingerprints;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.StatementTimeLimit;
import app.nzyme.core.database.generic.ThreeColumnWithKeyHistogramOrderColumn;
import app.nzyme.core.dot11.db.filters.Dot11BSSIDFilters;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.Filters;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import jakarta.annotation.Nullable;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.joda.time.DateTime;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/*
 * A fingerprint is a hash and says nothing about what it was built from. Taps report the parameter values behind
 * every fingerprint they send, and they are kept here per tap, so that two fingerprints can be compared.
 */
public class Fingerprints {

    private static final Logger LOG = LogManager.getLogger(Fingerprints.class);

    public static final int MAX_PARAMETER_SETS_PER_REPORT = 2048;
    public static final int MAX_FINGERPRINTS_OF_BSSID_PER_REPORT = 32;
    public static final int MAX_FINGERPRINTS_OF_BSSID = 50;

    // Anyone in range of a tap can make up fingerprints. Far more than any site has access point models.
    public static final int MAX_PARAMETER_SETS_PER_TAP = 25_000;
    private static final int STATEMENT_TIMEOUT_MS = 30_000;
    private static final int RESOLUTION_BATCH_SIZE = 1000;

    // Without a closest fingerprint, nothing is known that the observed one could be compared to.
    public record ExpectedComparison(boolean matches, @Nullable String closest, List<FingerprintParameter> differences) {}

    // What a monitored BSSID is expected to send. Parameters are the stored JSON, null if they are not known or not loaded.
    public record ExpectedFingerprint(String fingerprint, @Nullable String parameters, int frameTypes) {}

    public static final int IN_BEACONS = 1;
    public static final int IN_PROBE_RESPONSES = 2;

    public record Observation(String fingerprint, DateTime firstSeen, DateTime lastSeen, long reports,
                              boolean inBeacons, boolean inProbeResponses) {}

    private record StoredParameters(long id, String fingerprint, String parameters) {}

    public record FingerprintAccessPoints(String fingerprint, long accessPoints, long ssids) {}

    public record Distribution(long accessPoints,
                               long countedAccessPoints,
                               long fingerprints,
                               long fingerprintsOfOneAccessPoint,
                               long accessPointsWithSeveralFingerprints,
                               List<FingerprintAccessPoints> page) {}

    private final NzymeNode nzyme;
    private final ObjectMapper om;

    // Parameters of a fingerprint never change, so a row is only touched again to move its last seen time.
    private final Cache<String, Boolean> recentlyStored;
    private final Cache<String, Boolean> recentlyWarned;

    public Fingerprints(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.om = new ObjectMapper();
        this.recentlyStored = CacheBuilder.newBuilder()
                .maximumSize(100_000)
                .expireAfterWrite(1, TimeUnit.HOURS)
                .build();
        this.recentlyWarned = CacheBuilder.newBuilder()
                .maximumSize(10_000)
                .expireAfterWrite(1, TimeUnit.HOURS)
                .build();
    }

    // Returns what has to be passed to markStored() once the transaction of the handle is committed.
    public List<String> store(Handle handle,
                              UUID tapUuid,
                              DateTime timestamp,
                              @Nullable Map<String, Map<String, String>> reported) {
        List<String> stored = Lists.newArrayList();
        if (reported == null || reported.isEmpty()) {
            return stored;
        }

        // In order, so that two reports that hold the same fingerprints lock their rows in the same sequence.
        Map<String, FingerprintParameters> candidates = new TreeMap<>();
        int rejected = 0;
        for (Map.Entry<String, Map<String, String>> entry : reported.entrySet()) {
            if (candidates.size() >= MAX_PARAMETER_SETS_PER_REPORT) {
                break;
            }

            if (entry.getKey() == null || recentlyStored.getIfPresent(cacheKey(tapUuid, entry.getKey())) != null) {
                continue;
            }

            Optional<FingerprintParameters> parameters = FingerprintParameters.parseFor(entry.getKey(), entry.getValue());
            if (parameters.isEmpty()) {
                rejected++;
                continue;
            }

            candidates.put(entry.getKey(), parameters.get());
        }

        // Not expected from a tap of this version: its fingerprints then show without parameters everywhere.
        if (rejected > 0 && recentlyWarned.getIfPresent("rejected:" + tapUuid) == null) {
            recentlyWarned.put("rejected:" + tapUuid, true);
            LOG.warn("Tap [{}] reported <{}> fingerprints with parameters that do not belong to them. Not keeping " +
                    "those parameters.", tapUuid, rejected);
        }

        if (candidates.isEmpty()) {
            return stored;
        }

        /*
         * Fingerprints the tap is known for are always written. New ones only while the tap has room for them. A row
         * that covers the time of the report already is left alone: the cache above is per node and holds nothing
         * for reports that arrive late, which would otherwise rewrite every row with every report.
         */
        Set<String> known = Sets.newHashSet();
        handle.createQuery("SELECT fingerprint, (first_seen <= :timestamp AND last_seen >= :refresh_after " +
                        "AND fingerprint_medium IS NOT NULL AND fingerprint_low IS NOT NULL) AS current " +
                        "FROM dot11_fingerprints WHERE tap_uuid = :tap_uuid AND fingerprint IN (<fingerprints>)")
                .bind("tap_uuid", tapUuid)
                .bind("timestamp", timestamp)
                .bind("refresh_after", timestamp.minusHours(1))
                .bindList("fingerprints", candidates.keySet())
                .map((rs, ctx) -> Map.entry(rs.getString("fingerprint"), rs.getBoolean("current")))
                .forEach(row -> {
                    known.add(row.getKey());
                    if (row.getValue()) {
                        stored.add(cacheKey(tapUuid, row.getKey()));
                        candidates.remove(row.getKey());
                    }
                });

        if (candidates.isEmpty()) {
            return stored;
        }

        long room = Long.MAX_VALUE;
        if (!known.containsAll(candidates.keySet())) {
            room = MAX_PARAMETER_SETS_PER_TAP - handle.createQuery("SELECT COUNT(*) FROM dot11_fingerprints " +
                            "WHERE tap_uuid = :tap_uuid")
                    .bind("tap_uuid", tapUuid)
                    .mapTo(Long.class)
                    .one();
        }

        PreparedBatch batch = handle.prepareBatch("INSERT INTO dot11_fingerprints(tap_uuid, fingerprint, " +
                "fingerprint_medium, fingerprint_low, parameters, first_seen, last_seen) VALUES(:tap_uuid, " +
                ":fingerprint, :fingerprint_medium, :fingerprint_low, CAST(:parameters AS jsonb), " +
                ":timestamp, :timestamp) ON CONFLICT (fingerprint, tap_uuid) DO UPDATE SET " +
                "fingerprint_medium = EXCLUDED.fingerprint_medium, fingerprint_low = EXCLUDED.fingerprint_low, " +
                "first_seen = LEAST(dot11_fingerprints.first_seen, EXCLUDED.first_seen), " +
                "last_seen = GREATEST(dot11_fingerprints.last_seen, EXCLUDED.last_seen)");

        int skipped = 0;
        int written = 0;
        for (Map.Entry<String, FingerprintParameters> candidate : candidates.entrySet()) {
            if (!known.contains(candidate.getKey())) {
                if (room <= 0) {
                    skipped++;
                    continue;
                }

                room--;
            }

            batch.bind("tap_uuid", tapUuid)
                    .bind("fingerprint", candidate.getKey())
                    .bind("fingerprint_medium", candidate.getValue().fingerprint(FingerprintResolution.MEDIUM))
                    .bind("fingerprint_low", candidate.getValue().fingerprint(FingerprintResolution.LOW))
                    .bind("parameters", om.writeValueAsString(candidate.getValue().hexValues()))
                    .bind("timestamp", timestamp)
                    .add();
            written++;
            stored.add(cacheKey(tapUuid, candidate.getKey()));
        }

        if (written > 0) {
            batch.execute();
        }

        if (skipped > 0 && recentlyWarned.getIfPresent("full:" + tapUuid) == null) {
            recentlyWarned.put("full:" + tapUuid, true);
            LOG.warn("Tap [{}] holds parameters of <{}> fingerprints, which is the most that are kept per tap. Not " +
                    "keeping the parameters of <{}> new fingerprints.", tapUuid, MAX_PARAMETER_SETS_PER_TAP, skipped);
        }

        return stored;
    }

    // One row per statement: a transaction that held several would lock them in another order than reports do.
    public void calculateMissingResolutions() {
        try {
            long cursor = 0;
            long calculated = 0;

            while (true) {
                long after = cursor;
                List<StoredParameters> rows = nzyme.getDatabase().withHandle(handle ->
                        handle.createQuery("SELECT id, fingerprint, parameters::text AS parameters " +
                                        "FROM dot11_fingerprints WHERE id > :after " +
                                        "AND (fingerprint_medium IS NULL OR fingerprint_low IS NULL) " +
                                        "ORDER BY id LIMIT :limit")
                                .bind("after", after)
                                .bind("limit", RESOLUTION_BATCH_SIZE)
                                .map((rs, ctx) -> new StoredParameters(
                                        rs.getLong("id"), rs.getString("fingerprint"), rs.getString("parameters")))
                                .list()
                );

                for (StoredParameters row : rows) {
                    cursor = row.id();

                    Optional<FingerprintParameters> parameters = parse(row.fingerprint(), row.parameters());
                    if (parameters.isEmpty()) {
                        continue;
                    }

                    nzyme.getDatabase().useHandle(handle ->
                            handle.createUpdate("UPDATE dot11_fingerprints SET fingerprint_medium = :fingerprint_medium, " +
                                            "fingerprint_low = :fingerprint_low WHERE id = :id")
                                    .bind("fingerprint_medium", parameters.get().fingerprint(FingerprintResolution.MEDIUM))
                                    .bind("fingerprint_low", parameters.get().fingerprint(FingerprintResolution.LOW))
                                    .bind("id", row.id())
                                    .execute()
                    );
                    calculated++;
                }

                if (rows.size() < RESOLUTION_BATCH_SIZE) {
                    break;
                }
            }

            if (calculated > 0) {
                LOG.info("Calculated the lower resolutions of <{}> access point fingerprints.", calculated);
            }
        } catch (Exception e) {
            LOG.error("Could not calculate the lower resolutions of access point fingerprints. Fingerprints that " +
                    "taps do not report again are not found at lower resolutions until the node is restarted.", e);
        }
    }

    public void markStored(List<String> keys) {
        keys.forEach(key -> recentlyStored.put(key, true));
    }

    private static String cacheKey(UUID tapUuid, String fingerprint) {
        return tapUuid + ":" + fingerprint;
    }

    // Of each fingerprint, the parameters that the tap that saw it last reported. Fingerprints no tap knows are missing.
    public Map<String, FingerprintParameters> findParameters(Collection<String> fingerprints, List<UUID> taps) {
        Map<String, FingerprintParameters> result = Maps.newHashMap();
        List<String> valid = fingerprints.stream().filter(FingerprintParameters::isFingerprint).distinct().toList();
        if (valid.isEmpty() || taps.isEmpty()) {
            return result;
        }

        nzyme.getDatabase().useHandle(handle ->
                handle.createQuery("SELECT DISTINCT ON (fingerprint) fingerprint, parameters::text AS parameters " +
                                "FROM dot11_fingerprints WHERE fingerprint IN (<fingerprints>) AND tap_uuid IN (<taps>) " +
                                "ORDER BY fingerprint, last_seen DESC")
                        .bindList("fingerprints", valid)
                        .bindList("taps", taps)
                        .map((rs, ctx) -> Map.entry(rs.getString("fingerprint"), rs.getString("parameters")))
                        .forEach(row -> parse(row.getKey(), row.getValue())
                                .ifPresent(parameters -> result.put(row.getKey(), parameters)))
        );

        return result;
    }

    /*
     * Whether an observed fingerprint is one that is expected of a BSSID. A fingerprint from beacons is held against
     * what is expected in beacons, and one from probe responses against what is expected in those. Probe responses
     * are heard rarely, so a BSSID often has nothing expected for them: a frame type without expected fingerprints
     * of its own is held against all of them.
     *
     * At a lower resolution, two fingerprints are the same if they are the same without the parameters the
     * resolution leaves out. That takes the parameters of both. An expected fingerprint without them is only ever
     * the same fingerprint, and so is an observed one.
     */
    public ExpectedComparison compareToExpected(String observed,
                                                int observedFrameTypes,
                                                @Nullable FingerprintParameters observedParameters,
                                                List<ExpectedFingerprint> expected,
                                                FingerprintResolution resolution) {
        List<List<ExpectedFingerprint>> held = heldAgainst(observedFrameTypes, expected);

        if (isExpectedAsReported(observed, observedFrameTypes, expected)) {
            return new ExpectedComparison(true, observed, List.of());
        }

        if (observedParameters == null) {
            return new ExpectedComparison(false, null, List.of());
        }

        Map<String, FingerprintParameters> expectedParameters = Maps.newHashMap();
        for (ExpectedFingerprint fingerprint : expected) {
            if (fingerprint.parameters() != null) {
                parse(fingerprint.fingerprint(), fingerprint.parameters())
                        .ifPresent(parameters -> expectedParameters.put(fingerprint.fingerprint(), parameters));
            }
        }

        boolean matches = true;
        String closest = null;
        List<FingerprintParameter> differences = List.of();
        for (List<ExpectedFingerprint> candidates : held) {
            boolean found = false;
            String closestOfType = null;
            List<FingerprintParameter> differencesOfType = List.of();
            for (ExpectedFingerprint candidate : candidates.stream()
                    .sorted((a, b) -> a.fingerprint().compareTo(b.fingerprint())).toList()) {
                FingerprintParameters candidateParameters = expectedParameters.get(candidate.fingerprint());
                if (candidate.fingerprint().equals(observed) || (candidateParameters != null
                        && observedParameters.matches(candidateParameters, resolution))) {
                    found = true;
                    break;
                }

                if (candidateParameters == null) {
                    continue;
                }

                List<FingerprintParameter> candidateDifferences = observedParameters.differences(candidateParameters, resolution);
                if (closestOfType == null || candidateDifferences.size() < differencesOfType.size()) {
                    closestOfType = candidate.fingerprint();
                    differencesOfType = candidateDifferences;
                }
            }

            // The alert names what the fingerprint differs from in the frames it is not expected in.
            if (!found) {
                matches = false;
                if (closestOfType != null && (closest == null || differencesOfType.size() < differences.size())) {
                    closest = closestOfType;
                    differences = differencesOfType;
                }
            }
        }

        return matches ? new ExpectedComparison(true, null, List.of()) : new ExpectedComparison(false, closest, differences);
    }

    // For each frame type the fingerprint was observed in, the expected fingerprints it has to be one of.
    private static List<List<ExpectedFingerprint>> heldAgainst(int observedFrameTypes, List<ExpectedFingerprint> expected) {
        List<List<ExpectedFingerprint>> held = Lists.newArrayList();
        for (int frameType : new int[]{IN_BEACONS, IN_PROBE_RESPONSES}) {
            if ((observedFrameTypes & frameType) != 0) {
                List<ExpectedFingerprint> ofType = expected.stream()
                        .filter(fingerprint -> (fingerprint.frameTypes() & frameType) != 0)
                        .toList();
                held.add(ofType.isEmpty() ? expected : ofType);
            }
        }

        // A report that does not say which frames a fingerprint is from.
        if (held.isEmpty()) {
            held.add(expected);
        }

        return held;
    }

    // True for the fingerprints that are expected without a look at their parameters, which is nearly all of them.
    public static boolean isExpectedAsReported(String observed, int observedFrameTypes, List<ExpectedFingerprint> expected) {
        return heldAgainst(observedFrameTypes, expected).stream().allMatch(candidates -> candidates.stream()
                .anyMatch(candidate -> candidate.fingerprint().equals(observed)));
    }

    // The stored form of the parameters of each fingerprint. Fingerprints no tap of the list knows are missing.
    public Map<String, String> findStoredParameters(Collection<String> fingerprints, List<UUID> taps) {
        Map<String, String> stored = Maps.newHashMap();
        for (List<String> some : Lists.partition(fingerprints.stream().distinct().toList(), 1000)) {
            findParameters(some, taps).forEach((fingerprint, parameters) ->
                    stored.put(fingerprint, om.writeValueAsString(parameters.hexValues())));
        }

        return stored;
    }

    // The parameters a report holds for one of its fingerprints, if they are its parameters.
    public static Optional<FingerprintParameters> reportedParameters(String fingerprint,
                                                                     @Nullable Map<String, Map<String, String>> reported) {
        return reported == null ? Optional.empty() : FingerprintParameters.parseFor(fingerprint, reported.get(fingerprint));
    }

    // What is kept of the fingerprints a report holds for a BSSID or one of its networks.
    public static List<String> reported(@Nullable List<String> fingerprints) {
        if (fingerprints == null) {
            return List.of();
        }

        return fingerprints.stream()
                .filter(FingerprintParameters::isFingerprint)
                .distinct()
                .limit(MAX_FINGERPRINTS_OF_BSSID_PER_REPORT)
                .toList();
    }

    public Optional<FingerprintParameters> parseStoredParameters(String fingerprint, @Nullable String json) {
        return json == null ? Optional.empty() : parse(fingerprint, json);
    }

    private Optional<FingerprintParameters> parse(String fingerprint, String json) {
        try {
            return FingerprintParameters.parseFor(fingerprint, om.readValue(json, new TypeReference<Map<String, String>>() {}));
        } catch (Exception e) {
            LOG.warn("Could not read stored parameters of fingerprint [{}].", fingerprint, e);
            return Optional.empty();
        }
    }

    // Null unless there is one frame type per fingerprint, each of beacons, probe responses or both.
    @Nullable
    public static Short[] frameTypes(List<String> fingerprints, @Nullable List<Integer> reported) {
        if (reported == null || reported.size() != fingerprints.size() || !reported(fingerprints).equals(fingerprints)) {
            return null;
        }

        Short[] frameTypes = new Short[reported.size()];
        for (int i = 0; i < frameTypes.length; i++) {
            Integer frameType = reported.get(i);
            if (frameType == null || frameType < IN_BEACONS || frameType > (IN_BEACONS | IN_PROBE_RESPONSES)) {
                return null;
            }

            frameTypes[i] = frameType.shortValue();
        }

        return frameTypes;
    }

    /*
     * The fingerprints of a BSSID, the one seen in most reports first. Reports of taps that do not tell the frame
     * types of a fingerprint only give them away if they hold a single fingerprint.
     * Throws TooMuchDataException if the taps recorded more than can be read in time.
     */
    public List<Observation> findObservationsOfBSSID(String bssid, TimeRange timeRange, List<UUID> taps) {
        if (taps.isEmpty()) {
            return List.of();
        }

        return StatementTimeLimit.run(nzyme.getDatabase(), STATEMENT_TIMEOUT_MS, handle ->
                handle.createQuery("WITH seen AS (" +
                            "SELECT fp AS fingerprint, MIN(b.created_at) AS first_seen, MAX(b.created_at) AS last_seen, " +
                            "COUNT(*) AS reports, " +
                            "COALESCE(BOOL_OR(u.frame_type IN (1, 3) OR (u.frame_type IS NULL " +
                            "AND CARDINALITY(b.fingerprints) = 1 AND b.hidden_beacon_advertisements > 0)), false) AS beacons, " +
                            "COALESCE(BOOL_OR(u.frame_type IN (2, 3) OR (u.frame_type IS NULL " +
                            "AND CARDINALITY(b.fingerprints) = 1 AND b.hidden_proberesp_advertisements > 0)), false) AS proberesps " +
                            "FROM dot11_bssids AS b " +
                            "CROSS JOIN LATERAL UNNEST(b.fingerprints, b.fingerprint_frame_types) AS u(fp, frame_type) " +
                            "WHERE b.bssid = :bssid AND b.tap_uuid IN (<taps>) " +
                            "AND b.created_at >= :tr_from AND b.created_at <= :tr_to AND u.fp IS NOT NULL " +
                            "GROUP BY fp ORDER BY reports DESC, fp LIMIT :limit), " +
                            "frames AS (" +
                            "SELECT s.fingerprints[1] AS fingerprint, BOOL_OR(s.beacon_advertisements > 0) AS beacons, " +
                            "BOOL_OR(s.proberesp_advertisements > 0) AS proberesps FROM dot11_ssids AS s " +
                            "WHERE s.bssid = :bssid AND s.tap_uuid IN (<taps>) " +
                            "AND s.created_at >= :tr_from AND s.created_at <= :tr_to " +
                            "AND CARDINALITY(s.fingerprints) = 1 GROUP BY s.fingerprints[1]) " +
                            "SELECT seen.fingerprint, seen.first_seen, seen.last_seen, seen.reports, " +
                            "seen.beacons OR COALESCE(frames.beacons, false) AS in_beacons, " +
                            "seen.proberesps OR COALESCE(frames.proberesps, false) AS in_probe_responses " +
                            "FROM seen LEFT JOIN frames ON frames.fingerprint = seen.fingerprint " +
                            "ORDER BY seen.reports DESC, seen.fingerprint")
                    .bind("bssid", bssid)
                    .bindList("taps", taps)
                    .bind("tr_from", timeRange.from())
                    .bind("tr_to", timeRange.to())
                    .bind("limit", MAX_FINGERPRINTS_OF_BSSID + 1)
                    .map((rs, ctx) -> new Observation(
                            rs.getString("fingerprint"),
                            new DateTime(rs.getTimestamp("first_seen")),
                            new DateTime(rs.getTimestamp("last_seen")),
                            rs.getLong("reports"),
                            rs.getBoolean("in_beacons"),
                            rs.getBoolean("in_probe_responses")
                    ))
                    .list()
        );
    }

    // Taps tell the frame types of a fingerprint per BSSID only. A report with several fingerprints for the SSID
    // takes them from the BSSID of the same report.
    public List<Observation> findObservationsOfSSID(String bssid, String ssid, TimeRange timeRange, List<UUID> taps) {
        if (taps.isEmpty()) {
            return List.of();
        }

        return StatementTimeLimit.run(nzyme.getDatabase(), STATEMENT_TIMEOUT_MS, handle ->
                handle.createQuery("SELECT u.fp AS fingerprint, MIN(s.created_at) AS first_seen, " +
                            "MAX(s.created_at) AS last_seen, COUNT(*) AS reports, " +
                            "COALESCE(BOOL_OR(s.beacon_advertisements > 0 AND (CARDINALITY(s.fingerprints) = 1 " +
                            "OR f.frame_types IN (1, 3))), false) AS in_beacons, " +
                            "COALESCE(BOOL_OR(s.proberesp_advertisements > 0 AND (CARDINALITY(s.fingerprints) = 1 " +
                            "OR f.frame_types IN (2, 3))), false) AS in_probe_responses " +
                            "FROM dot11_ssids AS s " +
                            "CROSS JOIN LATERAL UNNEST(s.fingerprints) AS u(fp) " +
                            "LEFT JOIN LATERAL (" +
                            "SELECT BIT_OR(t.frame_type) AS frame_types FROM dot11_bssids AS b " +
                            "CROSS JOIN LATERAL UNNEST(b.fingerprints, b.fingerprint_frame_types) AS t(fp, frame_type) " +
                            "WHERE b.id = s.bssid_id AND CARDINALITY(s.fingerprints) > 1 AND t.fp = u.fp" +
                            ") AS f ON TRUE " +
                            "WHERE s.bssid = :bssid AND s.ssid = :ssid AND s.tap_uuid IN (<taps>) " +
                            "AND s.created_at >= :tr_from AND s.created_at <= :tr_to AND u.fp IS NOT NULL " +
                            "GROUP BY u.fp ORDER BY reports DESC, u.fp LIMIT :limit")
                    .bind("bssid", bssid)
                    .bind("ssid", ssid)
                    .bindList("taps", taps)
                    .bind("tr_from", timeRange.from())
                    .bind("tr_to", timeRange.to())
                    .bind("limit", MAX_FINGERPRINTS_OF_BSSID + 1)
                    .map((rs, ctx) -> new Observation(
                            rs.getString("fingerprint"),
                            new DateTime(rs.getTimestamp("first_seen")),
                            new DateTime(rs.getTimestamp("last_seen")),
                            rs.getLong("reports"),
                            rs.getBoolean("in_beacons"),
                            rs.getBoolean("in_probe_responses")
                    ))
                    .list()
        );
    }

    /*
     * The fingerprints of an access point are those of its rows that match the filters, not all it was recorded with.
     * Throws TooMuchDataException if the taps recorded more than can be read in time.
     */
    public Distribution findDistribution(TimeRange timeRange,
                                         Filters filters,
                                         FingerprintResolution resolution,
                                         ThreeColumnWithKeyHistogramOrderColumn orderColumn,
                                         OrderDirection orderDirection,
                                         int limit,
                                         int offset,
                                         List<UUID> taps) {
        if (taps.isEmpty()) {
            return new Distribution(0, 0, 0, 0, 0, List.of());
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new Dot11BSSIDFilters());

        String resolved;
        String resolving;
        switch (resolution) {
            case HIGH -> {
                resolved = "f.fp";
                resolving = "";
            }
            case MEDIUM, LOW -> {
                String column = resolution == FingerprintResolution.MEDIUM ? "fingerprint_medium" : "fingerprint_low";
                resolved = "at_resolution." + column;
                resolving = "LEFT JOIN LATERAL (SELECT d." + column + " FROM dot11_fingerprints AS d " +
                        "WHERE d.fingerprint = f.fp AND d.tap_uuid IN (<taps>) AND d." + column + " IS NOT NULL " +
                        "LIMIT 1) AS at_resolution ON TRUE ";
            }
            default -> throw new IllegalArgumentException("Unknown resolution [" + resolution + "].");
        }

        String order = switch (orderColumn) {
            case KEY -> "fingerprint " + orderDirection;
            case VALUE1 -> "access_points " + orderDirection + ", fingerprint";
            case VALUE2 -> "ssids " + orderDirection + ", fingerprint";
        };

        return StatementTimeLimit.run(nzyme.getDatabase(), STATEMENT_TIMEOUT_MS, handle -> {
            List<Distribution> rows = handle.createQuery("WITH matching AS (" +
                            "SELECT b.bssid, ARRAY_AGG(DISTINCT fp) FILTER (WHERE fp IS NOT NULL) AS fingerprints, " +
                            "ARRAY_AGG(DISTINCT s.ssid) FILTER (WHERE s.ssid IS NOT NULL) AS ssids " +
                            "FROM dot11_bssids AS b " +
                            "LEFT JOIN dot11_ssids AS s ON b.id = s.bssid_id " +
                            "LEFT JOIN dot11_bssid_clients AS c ON b.id = c.bssid_id " +
                            "LEFT JOIN LATERAL UNNEST(b.fingerprints) AS fp ON TRUE " +
                            "WHERE b.created_at >= :tr_from AND b.created_at <= :tr_to " +
                            "AND b.tap_uuid IN (<taps>) " + filterFragment.whereSql() +
                            "GROUP BY b.bssid HAVING 1=1 " + filterFragment.havingSql() + "), " +
                            "pairs AS (" +
                            "SELECT DISTINCT m.bssid, " + resolved + " AS fingerprint, m.ssids " +
                            "FROM matching AS m CROSS JOIN LATERAL UNNEST(m.fingerprints) AS f(fp) " + resolving +
                            "WHERE " + resolved + " IS NOT NULL), " +
                            "groups AS (" +
                            "SELECT p.fingerprint, COUNT(DISTINCT p.bssid) AS access_points, " +
                            "COUNT(DISTINCT ssid) AS ssids " +
                            "FROM pairs AS p LEFT JOIN LATERAL UNNEST(p.ssids) AS ssid ON TRUE " +
                            "GROUP BY p.fingerprint), " +
                            "totals AS (" +
                            "SELECT (SELECT COUNT(*) FROM matching) AS total_access_points, " +
                            "(SELECT COUNT(DISTINCT bssid) FROM pairs) AS counted_access_points, " +
                            "(SELECT COUNT(*) FROM groups) AS total_fingerprints, " +
                            "(SELECT COUNT(*) FROM groups WHERE access_points = 1) AS of_one_access_point, " +
                            "(SELECT COUNT(*) FROM (SELECT bssid FROM pairs GROUP BY bssid HAVING COUNT(*) > 1) " +
                            "AS several) AS with_several_fingerprints) " +
                            "SELECT totals.*, page.* FROM totals " +
                            "LEFT JOIN (SELECT * FROM groups ORDER BY " + order + " LIMIT :limit OFFSET :offset) " +
                            "AS page ON TRUE ORDER BY " + order)
                    .bindList("taps", taps)
                    .bindMap(filterFragment.bindings())
                    .bind("tr_from", timeRange.from())
                    .bind("tr_to", timeRange.to())
                    .bind("limit", limit)
                    .bind("offset", offset)
                    .map((rs, ctx) -> new Distribution(
                            rs.getLong("total_access_points"),
                            rs.getLong("counted_access_points"),
                            rs.getLong("total_fingerprints"),
                            rs.getLong("of_one_access_point"),
                            rs.getLong("with_several_fingerprints"),
                            rs.getString("fingerprint") == null ? List.of() : List.of(new FingerprintAccessPoints(
                                    rs.getString("fingerprint"), rs.getLong("access_points"), rs.getLong("ssids")
                            ))
                    ))
                    .list();

            Distribution totals = rows.get(0);
            return new Distribution(
                    totals.accessPoints(),
                    totals.countedAccessPoints(),
                    totals.fingerprints(),
                    totals.fingerprintsOfOneAccessPoint(),
                    totals.accessPointsWithSeveralFingerprints(),
                    rows.stream().flatMap(row -> row.page().stream()).toList()
            );
        });
    }

}
