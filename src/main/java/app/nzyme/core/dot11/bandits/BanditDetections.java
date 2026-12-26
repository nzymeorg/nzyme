package app.nzyme.core.dot11.bandits;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.database.OrderDirection;
import app.nzyme.core.database.StatementTimeLimit;
import app.nzyme.core.database.TooMuchDataException;
import app.nzyme.core.dot11.db.TapBasedSignalStrengthResultHistogramEntry;
import app.nzyme.core.rest.TrilaterationLocator;
import app.nzyme.core.shared.db.TapBasedSignalStrengthResult;
import app.nzyme.core.util.Bucketing;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.FilterSql;
import app.nzyme.core.util.filters.FilterSqlFragment;
import app.nzyme.core.util.filters.Filters;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.jdbi.v3.core.statement.SqlStatement;
import org.joda.time.DateTime;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

// A detection without a device has an empty device ID: the unique key cannot hold NULL.
public class BanditDetections {

    public static final int MAX_SSIDS = 32;
    public static final int MAX_FINGERPRINTS = 32;
    public static final int MAX_DETAILS = 8;
    public static final int MAX_DETAIL_LENGTH = 256;

    public static final int MAX_DETECTIONS_PER_BANDIT_AND_TAP = 1000;
    public static final int REPLACEABLE_AFTER_MINUTES = 60;

    private static final long DEVICE_SIGNAL_BUCKET_MS = TrilaterationLocator.SHORTEST_BUCKET_MS;

    public static final int MAX_DEVICE_SIGNALS_PER_TAP_AND_BUCKET = 100;

    public static final int MAX_SENDER_SIGNALS_PER_TAP_AND_BUCKET = 100;
    public static final int MAX_SENDERS_PER_BSSID_CLOCK_AND_REPORT = 4;
    public static final int MAX_SENDERS_LISTED = 50;
    public static final int SENDERS_WINDOW_DAYS = 7;
    private static final int SENDERS_TIME_LIMIT_MS = 30_000;
    private static final int LIST_TIME_LIMIT_MS = 30_000;
    public static final int MAX_LIMITS_LISTED = 100;

    private static final int MAX_SENDER_START_TIMES = 50_000;

    public static final int SENDERS_COUNTED_MINUTES = 15;
    public static final int ACTIVE_MINUTES = 5;
    private static final int MAX_COUNTED_SENDER_START_TIMES = 100_000;

    public static final int MAX_SAME_SENDER_DETECTIONS = 25;
    private static final int MAX_SAME_SENDER_ROWS = 5_000;

    private static final List<String> KNOWN_SOURCES = Arrays.stream(BanditSource.values()).map(Enum::name).toList();

    private static final String SCOPE_SQL = "WHERE last_seen >= :tr_from AND first_seen <= :tr_to " +
            "AND tap_uuid IN (<taps>) AND bandit_source IN (<known_sources>) ";

    private static final String DETECTION_SQL = "SELECT detection_uuid, bandit_source, bandit_id, bssid, " +
            "device_id, (ARRAY_AGG(device_name ORDER BY last_seen DESC, id DESC))[1] AS device_name, " +
            "(ARRAY_AGG(bandit_name ORDER BY last_seen DESC, id DESC))[1] AS bandit_name, " +
            "(ARRAY_AGG(rule_id ORDER BY last_seen DESC, id DESC))[1] AS rule_id, " +
            "(ARRAY_AGG(to_jsonb(ssids) ORDER BY last_seen DESC, id DESC))[1] AS ssids, " +
            "MIN(first_seen) AS first_seen, MAX(last_seen) AS last_seen, COUNT(*) AS tap_count, " +
            "MAX(signal_strength) AS signal_strength FROM dot11_bandit_detections ";

    /*
     * Reports lock the detections of their tap in the order of the key. Whatever deletes detections locks them in
     * that order first, or it and a report wait for each other until the database ends one of them.
     */
    private static final String LOCKED_IN_KEY_ORDER_SQL = "SELECT id FROM dot11_bandit_detections ";
    private static final String KEY_ORDER_FOR_UPDATE_SQL = "ORDER BY tap_uuid, bandit_source COLLATE \"C\", " +
            "bandit_id COLLATE \"C\", bssid COLLATE \"C\", device_id COLLATE \"C\" FOR UPDATE";

    // The order of the "C" collation, which is not the order of Java strings beyond the Basic Multilingual Plane.
    private static final Comparator<String> KEY_ORDER = (a, b) -> {
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            int x = a.codePointAt(i);
            int y = b.codePointAt(j);
            if (x != y) {
                return Integer.compare(x, y);
            }

            i += Character.charCount(x);
            j += Character.charCount(y);
        }

        return Integer.compare(a.length() - i, b.length() - j);
    };

    private static final String GROUP_SQL = "GROUP BY detection_uuid, bandit_source, bandit_id, bssid, device_id ";

    private static final ObjectMapper OM = JsonMapper.builder().build();

    private final NzymeNode nzyme;

    public BanditDetections(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public enum OrderColumn {

        BANDIT_NAME("bandit_name"),
        BSSID("bssid"),
        DEVICE_NAME("device_name"),
        TAP_COUNT("tap_count"),
        SIGNAL_STRENGTH("signal_strength"),
        FIRST_SEEN("first_seen"),
        LAST_SEEN("last_seen");

        private final String columnName;

        OrderColumn(String columnName) {
            this.columnName = columnName;
        }

        public String getColumnName() {
            return columnName;
        }

    }

    public record Detection(UUID uuid,
                            BanditSource banditSource,
                            String banditId,
                            String banditName,
                            String bssid,
                            @Nullable String deviceId,
                            @Nullable String deviceName,
                            String ruleId,
                            List<String> ssids,
                            DateTime firstSeen,
                            DateTime lastSeen,
                            int tapCount,
                            @Nullable Integer signalStrength) { }

    public record Covered(int total, List<Detection> detections) { }

    public record Stored(DateTime lastSeen, Set<String> ssids, Set<String> fingerprints) {

        private Stored addedTo(Map<UUID, Stored> detections, UUID uuid) {
            return detections.merge(uuid, this, (known, tap) -> {
                known.ssids().addAll(tap.ssids());
                known.fingerprints().addAll(tap.fingerprints());

                return new Stored(tap.lastSeen().isAfter(known.lastSeen()) ? tap.lastSeen() : known.lastSeen(),
                        known.ssids(), known.fingerprints());
            });
        }

    }

    public record Sighting(UUID tapUuid,
                           String banditName,
                           String ruleId,
                           List<BanditMatcher.Evidence> evidence,
                           List<String> ssids,
                           List<String> fingerprints,
                           Map<String, String> details,
                           @Nullable Integer signalStrength,
                           DateTime firstSeen,
                           DateTime lastSeen) { }

    public record BanditCount(BanditSource banditSource, String banditId, String banditName, long detections) { }

    public record HistogramBucket(DateTime bucket, long detections) { }

    public record New(UUID tapUuid,
                      BanditMatcher.Match match,
                      BanditObservation observation,
                      @Nullable Integer signalStrength) { }

    public record Recorded(List<New> stored, List<BanditDefinition> limited) { }

    public record LimitReached(UUID tapUuid, BanditSource banditSource, String banditId, String banditName) { }

    public record ReportedSender(String bssid, BanditSenders.Id id, int signalStrength) { }

    public static UUID detectionUuid(UUID organizationId,
                                     UUID tenantId,
                                     BanditDefinition bandit,
                                     String bssid,
                                     @Nullable String deviceId) {
        String key = organizationId + "|" + tenantId + "|" + bandit.source() + "|" + bandit.id() + "|" + bssid
                + (deviceId == null || deviceId.isEmpty() ? "" : "|" + deviceId);
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    Recorded record(Handle handle, UUID organizationId, UUID tenantId, List<New> reported, DateTime at) {
        if (reported.isEmpty()) {
            return new Recorded(List.of(), List.of());
        }

        Recorded recorded = withinLimit(handle, reported, at);
        List<New> detections = recorded.stored();
        if (detections.isEmpty()) {
            return recorded;
        }

        PreparedBatch batch = handle.prepareBatch("INSERT INTO dot11_bandit_detections AS d(detection_uuid, " +
                "tap_uuid, bandit_source, bandit_id, bandit_name, bssid, device_id, device_name, rule_id, " +
                "evidence, ssids, fingerprints, details, signal_strength, first_seen, last_seen) " +
                "VALUES(:detection_uuid, :tap_uuid, :bandit_source, :bandit_id, :bandit_name, :bssid, :device_id, " +
                ":device_name, :rule_id, CAST(:evidence AS jsonb), :ssids, :fingerprints, " +
                "CAST(:details AS jsonb), :signal_strength, :at, :at) " +
                "ON CONFLICT (tap_uuid, bandit_source, bandit_id, bssid, device_id) DO UPDATE SET " +
                "bandit_name = CASE WHEN EXCLUDED.last_seen >= d.last_seen THEN EXCLUDED.bandit_name " +
                "ELSE d.bandit_name END, " +
                "device_name = CASE WHEN EXCLUDED.last_seen >= d.last_seen THEN EXCLUDED.device_name " +
                "ELSE d.device_name END, " +
                "rule_id = CASE WHEN EXCLUDED.last_seen >= d.last_seen THEN EXCLUDED.rule_id ELSE d.rule_id END, " +
                "evidence = CASE WHEN EXCLUDED.last_seen >= d.last_seen THEN EXCLUDED.evidence ELSE d.evidence END, " +
                "details = CASE WHEN EXCLUDED.last_seen >= d.last_seen THEN EXCLUDED.details ELSE d.details END, " +
                "signal_strength = CASE WHEN EXCLUDED.last_seen >= d.last_seen THEN EXCLUDED.signal_strength " +
                "ELSE d.signal_strength END, " +
                "ssids = ARRAY(SELECT DISTINCT s FROM unnest(d.ssids || EXCLUDED.ssids) AS s ORDER BY s " +
                "LIMIT " + MAX_SSIDS + "), " +
                "fingerprints = ARRAY(SELECT DISTINCT f FROM unnest(d.fingerprints || EXCLUDED.fingerprints) AS f " +
                "ORDER BY f LIMIT " + MAX_FINGERPRINTS + "), " +
                "first_seen = LEAST(d.first_seen, EXCLUDED.first_seen), " +
                "last_seen = GREATEST(d.last_seen, EXCLUDED.last_seen)");

        List<New> ordered = detections.stream()
                .sorted(Comparator.comparing((New d) -> d.match().definition().source().name(), KEY_ORDER)
                        .thenComparing(d -> d.match().definition().id(), KEY_ORDER)
                        .thenComparing(d -> d.observation().bssid(), KEY_ORDER)
                        .thenComparing(d -> deviceIdOf(d.observation()), KEY_ORDER))
                .toList();

        for (New detection : ordered) {
            BanditDefinition bandit = detection.match().definition();
            BanditObservation observation = detection.observation();

            batch.bind("detection_uuid", detectionUuid(organizationId, tenantId, bandit, observation.bssid(),
                            observation.deviceId()))
                    .bind("tap_uuid", detection.tapUuid())
                    .bind("bandit_source", bandit.source().name())
                    .bind("bandit_id", bandit.id())
                    .bind("bandit_name", bandit.name())
                    .bind("bssid", observation.bssid())
                    .bind("device_id", deviceIdOf(observation))
                    .bind("device_name", observation.deviceName())
                    .bind("rule_id", detection.match().rule().id())
                    .bind("evidence", OM.writeValueAsString(detection.match().evidence()))
                    .bindBySqlType("ssids", observation.ssids().stream().sorted().limit(MAX_SSIDS)
                            .toArray(String[]::new), Types.ARRAY)
                    .bindBySqlType("fingerprints", observation.fingerprintsHigh().stream().sorted()
                            .limit(MAX_FINGERPRINTS).toArray(String[]::new), Types.ARRAY)
                    .bind("details", observation.details().isEmpty() ? null
                            : OM.writeValueAsString(observation.details()))
                    .bind("signal_strength", detection.signalStrength())
                    .bind("at", at)
                    .add();
        }

        batch.execute();

        return recorded;
    }

    private Recorded withinLimit(Handle handle, List<New> reported, DateTime at) {
        Map<String, List<New>> byBandit = new LinkedHashMap<>();
        for (New detection : reported) {
            BanditDefinition bandit = detection.match().definition();
            byBandit.computeIfAbsent(detection.tapUuid() + "|" + bandit.source() + "|" + bandit.id(),
                    k -> new ArrayList<>()).add(detection);
        }

        List<New> stored = new ArrayList<>();
        List<BanditDefinition> limited = new ArrayList<>();
        for (List<New> ofBandit : byBandit.values()) {
            UUID tapUuid = ofBandit.get(0).tapUuid();
            BanditDefinition bandit = ofBandit.get(0).match().definition();

            int held = handle.createQuery("SELECT COUNT(*) FROM (SELECT 1 FROM dot11_bandit_detections " +
                            "WHERE tap_uuid = :tap_uuid AND bandit_source = :bandit_source " +
                            "AND bandit_id = :bandit_id LIMIT :limit) AS held")
                    .bind("tap_uuid", tapUuid)
                    .bind("bandit_source", bandit.source().name())
                    .bind("bandit_id", bandit.id())
                    .bind("limit", MAX_DETECTIONS_PER_BANDIT_AND_TAP + 1)
                    .mapTo(Integer.class)
                    .one();

            if (held + ofBandit.size() <= MAX_DETECTIONS_PER_BANDIT_AND_TAP) {
                stored.addAll(ofBandit);
                continue;
            }

            Set<String> inReport = new HashSet<>();
            for (New detection : ofBandit) {
                inReport.add(detection.observation().bssid() + "|" + deviceIdOf(detection.observation()));
            }

            Set<String> known = new HashSet<>();
            ArrayDeque<Map.Entry<String, Long>> replaceable = new ArrayDeque<>();
            handle.createQuery("SELECT id, bssid || '|' || device_id AS key, last_seen < :replaceable_before " +
                            "AS replaceable FROM dot11_bandit_detections WHERE tap_uuid = :tap_uuid " +
                            "AND bandit_source = :bandit_source AND bandit_id = :bandit_id " +
                            "ORDER BY last_seen ASC, id ASC")
                    .bind("tap_uuid", tapUuid)
                    .bind("bandit_source", bandit.source().name())
                    .bind("bandit_id", bandit.id())
                    .bind("replaceable_before", at.minusMinutes(REPLACEABLE_AFTER_MINUTES))
                    .map((rs, ctx) -> {
                        String key = rs.getString("key");
                        known.add(key);
                        if (rs.getBoolean("replaceable") && !inReport.contains(key)) {
                            replaceable.add(Map.entry(key, rs.getLong("id")));
                        }
                        return key;
                    })
                    .list();

            boolean refused = false;
            List<Long> replaced = new ArrayList<>();
            for (New detection : ofBandit) {
                String key = detection.observation().bssid() + "|" + deviceIdOf(detection.observation());
                if (known.contains(key)) {
                    stored.add(detection);
                } else if (known.size() < MAX_DETECTIONS_PER_BANDIT_AND_TAP) {
                    known.add(key);
                    stored.add(detection);
                } else if (!replaceable.isEmpty()) {
                    Map.Entry<String, Long> oldest = replaceable.poll();
                    known.remove(oldest.getKey());
                    replaced.add(oldest.getValue());
                    known.add(key);
                    stored.add(detection);
                } else {
                    refused = true;
                }
            }

            if (!replaced.isEmpty()) {
                handle.createUpdate("DELETE FROM dot11_bandit_detections WHERE id IN (" + LOCKED_IN_KEY_ORDER_SQL +
                                "WHERE id = ANY(:ids) " + KEY_ORDER_FOR_UPDATE_SQL + ")")
                        .bindArray("ids", Long.class, replaced)
                        .execute();
            }

            if (refused) {
                limited.add(bandit);
            }
        }

        return new Recorded(stored, limited);
    }

    void recordDeviceSignals(Handle handle, List<New> stored, DateTime at) {
        Map<UUID, Map<String, New>> devicesOfTaps = new TreeMap<>();
        for (New detection : stored) {
            if (detection.observation().deviceId() != null && detection.signalStrength() != null) {
                devicesOfTaps.computeIfAbsent(detection.tapUuid(), k -> new TreeMap<>())
                        .put(detection.observation().bssid() + "|" + detection.observation().deviceId(), detection);
            }
        }

        if (devicesOfTaps.isEmpty()) {
            return;
        }

        PreparedBatch batch = handle.prepareBatch("INSERT INTO dot11_bandit_device_signals AS s(tap_uuid, bssid, " +
                "device_id, bucket, signal_strength_sum, samples) " +
                "VALUES(:tap_uuid, :bssid, :device_id, :bucket, :signal_strength, 1) " +
                "ON CONFLICT (tap_uuid, bucket, bssid, device_id) DO UPDATE SET " +
                "signal_strength_sum = s.signal_strength_sum + EXCLUDED.signal_strength_sum, " +
                "samples = s.samples + 1");

        DateTime bucket = new DateTime(at.getMillis() - Math.floorMod(at.getMillis(), DEVICE_SIGNAL_BUCKET_MS));
        for (Map.Entry<UUID, Map<String, New>> tap : devicesOfTaps.entrySet()) {
            Set<String> held = new HashSet<>(handle.createQuery("SELECT bssid || '|' || device_id " +
                            "FROM dot11_bandit_device_signals WHERE tap_uuid = :tap_uuid AND bucket = :bucket")
                    .bind("tap_uuid", tap.getKey())
                    .bind("bucket", bucket)
                    .mapTo(String.class)
                    .list());

            List<Map.Entry<String, New>> strongestFirst = new ArrayList<>(tap.getValue().entrySet());
            strongestFirst.sort(Comparator.comparing(
                    (Map.Entry<String, New> device) -> device.getValue().signalStrength()).reversed());

            // In the order of the keys, so that two reports of a tap that overlap cannot deadlock.
            Map<String, New> written = new TreeMap<>();
            int free = MAX_DEVICE_SIGNALS_PER_TAP_AND_BUCKET - held.size();
            for (Map.Entry<String, New> device : strongestFirst) {
                if (held.contains(device.getKey())) {
                    written.put(device.getKey(), device.getValue());
                } else if (free > 0) {
                    written.put(device.getKey(), device.getValue());
                    free--;
                }
            }

            for (New detection : written.values()) {
                batch.bind("tap_uuid", detection.tapUuid())
                        .bind("bssid", detection.observation().bssid())
                        .bind("device_id", detection.observation().deviceId())
                        .bind("bucket", bucket)
                        .bind("signal_strength", detection.signalStrength())
                        .add();
            }
        }

        if (batch.size() > 0) {
            batch.execute();
        }
    }

    // Returns the senders that were written. The others are over the limit of the tap.
    List<ReportedSender> recordSenderSignals(Handle handle, UUID tapUuid, List<ReportedSender> reported, DateTime at) {
        if (reported.isEmpty()) {
            return List.of();
        }

        DateTime bucket = new DateTime(at.getMillis() - Math.floorMod(at.getMillis(), DEVICE_SIGNAL_BUCKET_MS));

        Map<String, ReportedSender> senders = new TreeMap<>();
        for (ReportedSender sender : reported) {
            senders.put(sender.bssid() + "|" + sender.id(), sender);
        }

        Set<String> held = new HashSet<>(handle.createQuery("SELECT bssid || '|' || clock || ':' || clock_value " +
                        "FROM dot11_bandit_sender_signals WHERE tap_uuid = :tap_uuid AND bucket = :bucket")
                .bind("tap_uuid", tapUuid)
                .bind("bucket", bucket)
                .mapTo(String.class)
                .list());

        List<Map.Entry<String, ReportedSender>> strongestFirst = new ArrayList<>(senders.entrySet());
        strongestFirst.sort(Comparator.comparing(
                (Map.Entry<String, ReportedSender> sender) -> sender.getValue().signalStrength()).reversed());

        // In the order of the keys, so that two reports of a tap that overlap cannot deadlock.
        Map<String, ReportedSender> written = new TreeMap<>();
        int free = MAX_SENDER_SIGNALS_PER_TAP_AND_BUCKET - held.size();
        for (Map.Entry<String, ReportedSender> sender : strongestFirst) {
            if (held.contains(sender.getKey())) {
                written.put(sender.getKey(), sender.getValue());
            } else if (free > 0) {
                written.put(sender.getKey(), sender.getValue());
                free--;
            }
        }

        if (written.isEmpty()) {
            return List.of();
        }

        PreparedBatch batch = handle.prepareBatch("INSERT INTO dot11_bandit_sender_signals AS s(tap_uuid, bssid, " +
                "clock, clock_value, bucket, signal_strength_sum, samples, first_seen, last_seen) " +
                "VALUES(:tap_uuid, :bssid, :clock, :clock_value, :bucket, :signal_strength, 1, :at, :at) " +
                "ON CONFLICT (tap_uuid, bucket, bssid, clock, clock_value) DO UPDATE SET " +
                "signal_strength_sum = s.signal_strength_sum + EXCLUDED.signal_strength_sum, " +
                "samples = s.samples + 1, first_seen = LEAST(s.first_seen, EXCLUDED.first_seen), " +
                "last_seen = GREATEST(s.last_seen, EXCLUDED.last_seen)");

        for (ReportedSender sender : written.values()) {
            batch.bind("tap_uuid", tapUuid)
                    .bind("bssid", sender.bssid())
                    .bind("clock", sender.id().clock().name())
                    .bind("clock_value", sender.id().value())
                    .bind("bucket", bucket)
                    .bind("signal_strength", sender.signalStrength())
                    .bind("at", at)
                    .add();
        }

        batch.execute();

        return List.copyOf(written.values());
    }

    public record Senders(List<BanditSenders.Sender> senders, boolean more) { }

    public Senders findSenders(String bssid, DateTime until, List<UUID> taps) {
        if (taps.isEmpty()) {
            return new Senders(List.of(), false);
        }

        List<BanditSenders.Recorded> recorded = new ArrayList<>(StatementTimeLimit.runPlannedForItsValues(
                nzyme.getDatabase(), SENDERS_TIME_LIMIT_MS, handle ->
                        handle.createQuery("SELECT bucket, clock, clock_value, ARRAY_AGG(tap_uuid::text) AS taps, " +
                                        "MAX(signal_strength_sum::float8 / samples) AS signal_strength, " +
                                        "MIN(first_seen) AS first_seen, MAX(last_seen) AS last_seen " +
                                        "FROM dot11_bandit_sender_signals " +
                                        "WHERE bssid = :bssid AND bucket > :from AND bucket <= :until " +
                                        "AND tap_uuid IN (<taps>) GROUP BY bucket, clock, clock_value " +
                                        "ORDER BY bucket DESC, clock DESC, clock_value DESC LIMIT :limit")
                                .bind("bssid", bssid)
                                .bind("from", until.minusDays(SENDERS_WINDOW_DAYS))
                                .bind("until", until)
                                .bindList("taps", taps)
                                .bind("limit", MAX_SENDER_START_TIMES + 1)
                                .map((rs, ctx) -> new BanditSenders.Recorded(
                                        new DateTime(rs.getTimestamp("bucket")),
                                        senderId(rs),
                                        Arrays.stream((String[]) rs.getArray("taps").getArray())
                                                .map(UUID::fromString).collect(Collectors.toSet()),
                                        rs.getObject("signal_strength") == null
                                                ? null : rs.getDouble("signal_strength"),
                                        new DateTime(rs.getTimestamp("first_seen")),
                                        new DateTime(rs.getTimestamp("last_seen"))
                                ))
                                .list()
        ));

        boolean more = recorded.size() > MAX_SENDER_START_TIMES;
        if (more) {
            recorded.remove(recorded.size() - 1);
        }
        Collections.reverse(recorded);

        List<BanditSenders.Sender> senders = BanditSenders.of(recorded, until);

        return new Senders(
                senders.subList(0, Math.min(senders.size(), MAX_SENDERS_LISTED)),
                more || senders.size() > MAX_SENDERS_LISTED
        );
    }

    public Map<String, Integer> countSendersLastSeen(Map<String, DateTime> lastSeenOfBssids, List<UUID> taps) {
        if (taps.isEmpty() || lastSeenOfBssids.isEmpty()) {
            return Collections.emptyMap();
        }

        List<String> bssids = new ArrayList<>(lastSeenOfBssids.keySet());
        List<String> lastSeen = bssids.stream().map(bssid -> lastSeenOfBssids.get(bssid).toString()).toList();

        Map<String, List<BanditSenders.Recorded>> recorded = new HashMap<>();
        int rows = StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), LIST_TIME_LIMIT_MS, handle ->
                // One index lookup per BSSID. As a plain join the table is read whole once the list is long.
                handle.createQuery("SELECT d.bssid AS bssid, s.bucket AS bucket, s.clock AS clock, " +
                                "s.clock_value AS clock_value " +
                                "FROM UNNEST(:bssids, :last_seen) AS d(bssid, last_seen) " +
                                "CROSS JOIN LATERAL (SELECT DISTINCT r.bucket, r.clock, r.clock_value " +
                                "FROM dot11_bandit_sender_signals AS r WHERE r.bssid = d.bssid " +
                                "AND r.bucket > d.last_seen::timestamptz - :minutes * INTERVAL '1 minute' " +
                                "- :bucket_ms * INTERVAL '1 millisecond' " +
                                "AND r.bucket <= d.last_seen::timestamptz " +
                                "AND r.last_seen > d.last_seen::timestamptz - :minutes * INTERVAL '1 minute' " +
                                "AND r.first_seen <= d.last_seen::timestamptz AND r.tap_uuid IN (<taps>)) AS s " +
                                "ORDER BY d.bssid, s.bucket, s.clock, s.clock_value LIMIT :limit")
                        .bindArray("bssids", String.class, bssids)
                        .bindArray("last_seen", String.class, lastSeen)
                        .bind("minutes", SENDERS_COUNTED_MINUTES)
                        .bind("bucket_ms", DEVICE_SIGNAL_BUCKET_MS)
                        .bindList("taps", taps)
                        .bind("limit", MAX_COUNTED_SENDER_START_TIMES + 1)
                        .map((rs, ctx) -> {
                            DateTime bucket = new DateTime(rs.getTimestamp("bucket"));

                            return recorded.computeIfAbsent(rs.getString("bssid"), b -> new ArrayList<>())
                                    .add(new BanditSenders.Recorded(bucket, senderId(rs), Set.of(), null, bucket, bucket));
                        })
                        .list()
                        .size()
        );

        if (rows > MAX_COUNTED_SENDER_START_TIMES) {
            throw new TooMuchDataException();
        }

        Map<String, Integer> counts = new HashMap<>();
        for (String bssid : bssids) {
            counts.put(bssid, BanditSenders.of(recorded.getOrDefault(bssid, List.of()),
                    lastSeenOfBssids.get(bssid)).size());
        }

        return counts;
    }

    private static BanditSenders.Id senderId(ResultSet rs) throws SQLException {
        return new BanditSenders.Id(BanditSenders.Clock.valueOf(rs.getString("clock")), rs.getLong("clock_value"));
    }

    public record SameSenderDetection(BanditSenders.Id sender,
                                      UUID detectionUuid,
                                      String banditName,
                                      String bssid,
                                      DateTime lastSeen) { }

    public record SameSenders(Map<BanditSenders.Id, Integer> otherBssids,
                              List<SameSenderDetection> detections,
                              boolean more) { }

    public SameSenders findSameSenders(String bssid,
                                       DateTime until,
                                       List<BanditSenders.Sender> senders,
                                       List<UUID> taps) {
        if (taps.isEmpty() || senders.isEmpty()) {
            return new SameSenders(Map.of(), List.of(), false);
        }

        record Row(String bssid, long bucket, BanditSenders.Id id) { }

        // Every tap has a row of its own for a sender. Joined as they are, the rows grow with the square of the taps.
        List<Row> rows = StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), SENDERS_TIME_LIMIT_MS,
                handle -> handle.createQuery("WITH own AS MATERIALIZED (SELECT DISTINCT bucket, clock, clock_value " +
                                "FROM dot11_bandit_sender_signals WHERE bssid = :bssid AND bucket > :from " +
                                "AND bucket <= :until AND tap_uuid IN (<taps>)) " +
                                "SELECT other.bssid AS bssid, MAX(own.bucket) AS bucket, " +
                                "own.clock AS clock, own.clock_value AS clock_value FROM own " +
                                "JOIN dot11_bandit_sender_signals AS other ON other.bucket = own.bucket " +
                                "AND other.clock = own.clock " +
                                "AND other.clock_value >= own.clock_value - :tolerance " +
                                "AND other.clock_value <= own.clock_value + :tolerance " +
                                "AND other.bssid <> :bssid AND other.tap_uuid IN (<taps>) " +
                                "GROUP BY other.bssid, own.clock, own.clock_value " +
                                "ORDER BY bucket DESC, other.bssid ASC, own.clock ASC, own.clock_value ASC " +
                                "LIMIT :limit")
                        .bind("bssid", bssid)
                        .bind("from", until.minusDays(SENDERS_WINDOW_DAYS))
                        .bind("until", until)
                        .bind("tolerance", BanditSenders.TOLERANCE_SECONDS * 1000L)
                        .bindList("taps", taps)
                        .bind("limit", MAX_SAME_SENDER_ROWS + 1)
                        .map((rs, ctx) -> new Row(rs.getString("bssid"), rs.getTimestamp("bucket").getTime(),
                                senderId(rs)))
                        .list()
        );

        boolean more = rows.size() > MAX_SAME_SENDER_ROWS;

        Map<BanditSenders.Id, Set<String>> bssidsOfSenders = new HashMap<>();
        Map<String, BanditSenders.Id> senderOfBssids = new LinkedHashMap<>();
        for (Row row : rows) {
            for (BanditSenders.Sender sender : senders) {
                if (sender.recorded(row.bucket(), row.id())) {
                    bssidsOfSenders.computeIfAbsent(sender.id(), s -> new HashSet<>()).add(row.bssid());
                    senderOfBssids.putIfAbsent(row.bssid(), sender.id());
                    break;
                }
            }
        }

        Map<BanditSenders.Id, Integer> otherBssids = new HashMap<>();
        bssidsOfSenders.forEach((sender, bssids) -> otherBssids.put(sender, bssids.size()));

        if (senderOfBssids.isEmpty()) {
            return new SameSenders(otherBssids, List.of(), more);
        }

        List<String> listed = List.copyOf(senderOfBssids.keySet());
        List<SameSenderDetection> detections = StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(),
                LIST_TIME_LIMIT_MS, handle -> handle.createQuery("SELECT detection_uuid, bssid, " +
                                "(ARRAY_AGG(bandit_name ORDER BY last_seen DESC, id DESC))[1] AS bandit_name, " +
                                "MAX(last_seen) AS last_seen FROM dot11_bandit_detections " +
                                "WHERE bssid = ANY(:bssids) AND device_id = '' AND tap_uuid IN (<taps>) " +
                                "AND bandit_source IN (<known_sources>) GROUP BY detection_uuid, bssid " +
                                "ORDER BY last_seen DESC, detection_uuid ASC LIMIT :limit")
                        .bindArray("bssids", String.class, listed)
                        .bindList("taps", taps)
                        .bindList("known_sources", KNOWN_SOURCES)
                        .bind("limit", MAX_SAME_SENDER_DETECTIONS + 1)
                        .map((rs, ctx) -> new SameSenderDetection(
                                senderOfBssids.get(rs.getString("bssid")),
                                UUID.fromString(rs.getString("detection_uuid")),
                                rs.getString("bandit_name"),
                                rs.getString("bssid"),
                                new DateTime(rs.getTimestamp("last_seen"))
                        ))
                        .list()
        );

        return new SameSenders(
                otherBssids,
                detections.subList(0, Math.min(detections.size(), MAX_SAME_SENDER_DETECTIONS)),
                more || detections.size() > MAX_SAME_SENDER_DETECTIONS
        );
    }

    public List<TapBasedSignalStrengthResult> findSenderSignalStrengthPerTap(String bssid,
                                                                             BanditSenders.Sender sender,
                                                                             TimeRange timeRange,
                                                                             List<UUID> taps) {
        Optional<long[]> values = sender.valuesWithin(timeRange, DEVICE_SIGNAL_BUCKET_MS);
        if (taps.isEmpty() || values.isEmpty()) {
            return Collections.emptyList();
        }

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT s.tap_uuid AS tap_uuid, t.name AS tap_name, " +
                                "SUM(s.signal_strength_sum)::float8 / SUM(s.samples) AS signal_strength " +
                                "FROM dot11_bandit_sender_signals AS s LEFT JOIN taps AS t ON s.tap_uuid = t.uuid " +
                                "WHERE s.bssid = :bssid AND s.clock = :clock AND s.clock_value >= :lowest " +
                                "AND s.clock_value <= :highest AND s.tap_uuid IN (<taps>) " +
                                "AND s.bucket > :first_bucket_after AND s.bucket <= :tr_to " +
                                "GROUP BY s.tap_uuid, t.name ORDER BY signal_strength DESC")
                        .bind("bssid", bssid)
                        .bind("clock", sender.id().clock().name())
                        .bind("lowest", values.get()[0])
                        .bind("highest", values.get()[1])
                        .bindList("taps", taps)
                        .bind("first_bucket_after", timeRange.from().minus(DEVICE_SIGNAL_BUCKET_MS))
                        .bind("tr_to", timeRange.to())
                        .mapTo(TapBasedSignalStrengthResult.class)
                        .list()
        );
    }

    public List<TapBasedSignalStrengthResultHistogramEntry> findSenderSignalStrengthPerTapHistogram(
            String bssid,
            BanditSenders.Sender sender,
            TimeRange timeRange,
            Bucketing.BucketingConfiguration bucketing,
            List<UUID> taps) {
        Optional<long[]> values = sender.valuesWithin(timeRange, DEVICE_SIGNAL_BUCKET_MS);
        if (taps.isEmpty() || values.isEmpty()) {
            return Collections.emptyList();
        }

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT DATE_TRUNC(:date_trunc, s.bucket) AS bucket, " +
                                "s.tap_uuid AS tap_uuid, t.name AS tap_name, " +
                                "SUM(s.signal_strength_sum)::float8 / SUM(s.samples) AS signal_strength " +
                                "FROM dot11_bandit_sender_signals AS s LEFT JOIN taps AS t ON s.tap_uuid = t.uuid " +
                                "WHERE s.bssid = :bssid AND s.clock = :clock AND s.clock_value >= :lowest " +
                                "AND s.clock_value <= :highest AND s.tap_uuid IN (<taps>) " +
                                "AND s.bucket > :first_bucket_after AND s.bucket <= :tr_to " +
                                "GROUP BY s.tap_uuid, t.name, 1 ORDER BY 1 DESC")
                        .bind("bssid", bssid)
                        .bind("clock", sender.id().clock().name())
                        .bind("lowest", values.get()[0])
                        .bind("highest", values.get()[1])
                        .bindList("taps", taps)
                        .bind("first_bucket_after", timeRange.from().minus(DEVICE_SIGNAL_BUCKET_MS))
                        .bind("tr_to", timeRange.to())
                        .bind("date_trunc", bucketing.type().getDateTruncName())
                        .mapTo(TapBasedSignalStrengthResultHistogramEntry.class)
                        .list()
        );
    }

    public List<TapBasedSignalStrengthResult> findDeviceSignalStrengthPerTap(String bssid,
                                                                             String deviceId,
                                                                             TimeRange timeRange,
                                                                             List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT s.tap_uuid AS tap_uuid, t.name AS tap_name, " +
                                "SUM(s.signal_strength_sum)::float8 / SUM(s.samples) AS signal_strength " +
                                "FROM dot11_bandit_device_signals AS s LEFT JOIN taps AS t ON s.tap_uuid = t.uuid " +
                                "WHERE s.bssid = :bssid AND s.device_id = :device_id AND s.tap_uuid IN (<taps>) " +
                                "AND s.bucket > :first_bucket_after AND s.bucket <= :tr_to " +
                                "GROUP BY s.tap_uuid, t.name ORDER BY signal_strength DESC")
                        .bind("bssid", bssid)
                        .bind("device_id", deviceId)
                        .bindList("taps", taps)
                        .bind("first_bucket_after", timeRange.from().minus(DEVICE_SIGNAL_BUCKET_MS))
                        .bind("tr_to", timeRange.to())
                        .mapTo(TapBasedSignalStrengthResult.class)
                        .list()
        );
    }

    public List<TapBasedSignalStrengthResultHistogramEntry> findDeviceSignalStrengthPerTapHistogram(
            String bssid,
            String deviceId,
            TimeRange timeRange,
            Bucketing.BucketingConfiguration bucketing,
            List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT DATE_TRUNC(:date_trunc, s.bucket) AS bucket, " +
                                "s.tap_uuid AS tap_uuid, t.name AS tap_name, " +
                                "SUM(s.signal_strength_sum)::float8 / SUM(s.samples) AS signal_strength " +
                                "FROM dot11_bandit_device_signals AS s LEFT JOIN taps AS t ON s.tap_uuid = t.uuid " +
                                "WHERE s.bssid = :bssid AND s.device_id = :device_id AND s.tap_uuid IN (<taps>) " +
                                "AND s.bucket > :first_bucket_after AND s.bucket <= :tr_to " +
                                "GROUP BY s.tap_uuid, t.name, 1 ORDER BY 1 DESC")
                        .bind("bssid", bssid)
                        .bind("device_id", deviceId)
                        .bindList("taps", taps)
                        .bind("first_bucket_after", timeRange.from().minus(DEVICE_SIGNAL_BUCKET_MS))
                        .bind("tr_to", timeRange.to())
                        .bind("date_trunc", bucketing.type().getDateTruncName())
                        .mapTo(TapBasedSignalStrengthResultHistogramEntry.class)
                        .list()
        );
    }

    public List<LimitReached> findLimitsReached(List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), LIST_TIME_LIMIT_MS, handle ->
                handle.createQuery("SELECT tap_uuid, bandit_source, bandit_id, " +
                                "MAX(bandit_name) AS bandit_name " +
                                "FROM dot11_bandit_detections WHERE tap_uuid IN (<taps>) " +
                                "AND bandit_source IN (<known_sources>) " +
                                "GROUP BY tap_uuid, bandit_source, bandit_id HAVING COUNT(*) >= :limit " +
                                "ORDER BY bandit_name ASC, bandit_id ASC, tap_uuid ASC LIMIT " + MAX_LIMITS_LISTED)
                        .bindList("taps", taps)
                        .bindList("known_sources", KNOWN_SOURCES)
                        .bind("limit", MAX_DETECTIONS_PER_BANDIT_AND_TAP)
                        .map((rs, ctx) -> new LimitReached(
                                UUID.fromString(rs.getString("tap_uuid")),
                                BanditSource.valueOf(rs.getString("bandit_source")),
                                rs.getString("bandit_id"),
                                rs.getString("bandit_name")
                        ))
                        .list()
        );
    }

    private static String deviceIdOf(BanditObservation observation) {
        return observation.deviceId() == null ? "" : observation.deviceId();
    }

    public long count(TimeRange timeRange, Filters filters, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new BanditDetectionFilters());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), LIST_TIME_LIMIT_MS, handle ->
                bindScope(handle.createQuery("SELECT COUNT(DISTINCT detection_uuid) FROM dot11_bandit_detections " +
                        SCOPE_SQL + filterFragment.whereSql()), timeRange, taps, filterFragment)
                        .mapTo(Long.class)
                        .one()
        );
    }

    public List<Detection> findAll(TimeRange timeRange,
                                   Filters filters,
                                   List<UUID> taps,
                                   OrderColumn orderColumn,
                                   OrderDirection orderDirection,
                                   int limit,
                                   int offset) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new BanditDetectionFilters());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), LIST_TIME_LIMIT_MS, handle ->
                bindScope(handle.createQuery(DETECTION_SQL + SCOPE_SQL + filterFragment.whereSql() + " " +
                        GROUP_SQL + "ORDER BY <order_column> <order_direction> NULLS LAST, detection_uuid ASC " +
                        "LIMIT :limit OFFSET :offset"), timeRange, taps, filterFragment)
                        .define("order_column", orderColumn.getColumnName())
                        .define("order_direction", orderDirection)
                        .bind("limit", limit)
                        .bind("offset", offset)
                        .map((rs, ctx) -> detection(rs))
                        .list()
        );
    }

    public List<BanditCount> countByBandit(TimeRange timeRange, Filters filters, List<UUID> taps, int limit) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new BanditDetectionFilters());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), LIST_TIME_LIMIT_MS, handle ->
                bindScope(handle.createQuery("SELECT bandit_source, bandit_id, " +
                        "(ARRAY_AGG(bandit_name ORDER BY last_seen DESC, id DESC))[1] AS bandit_name, " +
                        "COUNT(DISTINCT detection_uuid) AS detections FROM dot11_bandit_detections " + SCOPE_SQL +
                        filterFragment.whereSql() + " GROUP BY bandit_source, bandit_id " +
                        "ORDER BY detections DESC, bandit_name ASC, bandit_id ASC LIMIT :limit"),
                        timeRange, taps, filterFragment)
                        .bind("limit", limit)
                        .map((rs, ctx) -> new BanditCount(
                                BanditSource.valueOf(rs.getString("bandit_source")),
                                rs.getString("bandit_id"),
                                rs.getString("bandit_name"),
                                rs.getLong("detections")
                        ))
                        .list()
        );
    }

    public List<HistogramBucket> histogram(TimeRange timeRange,
                                           Bucketing.BucketingConfiguration bucketing,
                                           Filters filters,
                                           List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new BanditDetectionFilters());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), LIST_TIME_LIMIT_MS, handle ->
                bindScope(handle.createQuery("SELECT DATE_TRUNC(:date_trunc, first_seen) AS bucket, " +
                        "COUNT(*) AS detections FROM (SELECT MIN(first_seen) AS first_seen " +
                        "FROM dot11_bandit_detections " + SCOPE_SQL + filterFragment.whereSql() + " " +
                        "GROUP BY detection_uuid) AS detected WHERE first_seen >= :tr_from " +
                        "GROUP BY bucket ORDER BY bucket DESC"), timeRange, taps, filterFragment)
                        .bind("date_trunc", bucketing.type().getDateTruncName())
                        .map((rs, ctx) -> new HistogramBucket(
                                new DateTime(rs.getTimestamp("bucket")), rs.getLong("detections")
                        ))
                        .list()
        );
    }

    public Optional<Detection> findOne(UUID uuid, List<UUID> taps) {
        if (taps.isEmpty()) {
            return Optional.empty();
        }

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery(DETECTION_SQL + "WHERE detection_uuid = :uuid AND tap_uuid IN (<taps>) " +
                                "AND bandit_source IN (<known_sources>) " + GROUP_SQL)
                        .bind("uuid", uuid)
                        .bindList("taps", taps)
                        .bindList("known_sources", KNOWN_SOURCES)
                        .map((rs, ctx) -> detection(rs))
                        .findOne()
        );
    }

    public List<Sighting> findSightings(UUID uuid, List<UUID> taps) {
        if (taps.isEmpty()) {
            return Collections.emptyList();
        }

        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT * FROM dot11_bandit_detections WHERE detection_uuid = :uuid " +
                                "AND tap_uuid IN (<taps>) ORDER BY last_seen DESC, id DESC")
                        .bind("uuid", uuid)
                        .bindList("taps", taps)
                        .map((rs, ctx) -> sighting(rs))
                        .list()
        );
    }

    public int delete(List<UUID> uuids, List<UUID> taps) {
        if (uuids.isEmpty() || taps.isEmpty()) {
            return 0;
        }

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), LIST_TIME_LIMIT_MS, handle ->
                handle.createQuery("WITH deleted AS (DELETE FROM dot11_bandit_detections WHERE id IN (" +
                                LOCKED_IN_KEY_ORDER_SQL +
                                "WHERE detection_uuid IN (<uuids>) AND tap_uuid IN (<taps>) " +
                                KEY_ORDER_FOR_UPDATE_SQL + ") " +
                                "RETURNING detection_uuid) SELECT COUNT(DISTINCT detection_uuid) FROM deleted")
                        .bindList("uuids", uuids)
                        .bindList("taps", taps)
                        .mapTo(Integer.class)
                        .one()
        );
    }

    public Covered findCovered(BanditExclusions.Exclusion exclusion, List<UUID> taps, int limit) {
        if (taps.isEmpty()) {
            return new Covered(0, List.of());
        }

        String covered = coveredSql(exclusion);

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), LIST_TIME_LIMIT_MS, handle -> {
            int total = bindCovered(handle.createQuery("SELECT COUNT(*) FROM (" + covered + ") AS covered"),
                    exclusion, taps)
                    .mapTo(Integer.class)
                    .one();

            if (total == 0) {
                return new Covered(0, List.of());
            }

            return new Covered(total, bindCovered(handle.createQuery(DETECTION_SQL +
                    "WHERE tap_uuid IN (<taps>) AND bandit_source IN (<known_sources>) AND detection_uuid IN (" +
                    covered + ") " + GROUP_SQL + "ORDER BY last_seen DESC, detection_uuid ASC LIMIT :limit"),
                    exclusion, taps)
                    .bind("limit", limit)
                    .map((rs, ctx) -> detection(rs))
                    .list());
        });
    }

    public int deleteCovered(BanditExclusions.Exclusion exclusion, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), LIST_TIME_LIMIT_MS, handle ->
                bindCovered(handle.createQuery("WITH deleted AS (DELETE FROM dot11_bandit_detections WHERE id IN (" +
                        LOCKED_IN_KEY_ORDER_SQL + "WHERE tap_uuid IN (<taps>) AND detection_uuid IN (" +
                        coveredSql(exclusion) + ") " + KEY_ORDER_FOR_UPDATE_SQL +
                        ") RETURNING detection_uuid) SELECT COUNT(DISTINCT detection_uuid) FROM deleted"),
                        exclusion, taps)
                        .mapTo(Integer.class)
                        .one()
        );
    }

    /*
     * The rule of Bandits.excludedBy. A detection has one bandit, one BSSID and one device ID on all taps. An
     * exclusion that is not enabled leaves nothing out, so it covers what it would leave out once it is enabled.
     */
    private static String coveredSql(BanditExclusions.Exclusion exclusion) {
        BanditExclusions.Criteria criteria = exclusion.criteria();
        StringBuilder sql = new StringBuilder("SELECT detection_uuid FROM dot11_bandit_detections " +
                "WHERE tap_uuid IN (<taps>) AND bandit_source IN (<known_sources>) ");

        if (criteria.banditId() != null) {
            sql.append("AND bandit_source = :covered_bandit_source AND bandit_id = :covered_bandit_id ");
        }

        if (criteria.bssid() != null) {
            sql.append("AND bssid = :covered_bssid ");
        }

        if (criteria.deviceId() != null) {
            sql.append("AND LOWER(device_id) = LOWER(:covered_device_id) ");
        }

        List<String> ofAllTaps = new ArrayList<>();
        if (exclusion.enabled()) {
            ofAllTaps.add("MAX(last_seen) <= :covered_applied_by");
        }

        if (criteria.ssid() != null) {
            ofAllTaps.add("BOOL_OR(:covered_ssid = ANY(ssids))");
        }

        if (criteria.fingerprint() != null) {
            ofAllTaps.add("BOOL_OR(:covered_fingerprint = ANY(fingerprints) OR EXISTS (SELECT 1 FROM " +
                    "jsonb_array_elements(CASE WHEN jsonb_typeof(evidence) = 'array' THEN evidence " +
                    "ELSE '[]'::jsonb END) AS e WHERE e->>'observable' LIKE 'fingerprint%' " +
                    "AND e->>'observed' = :covered_fingerprint))");
        }

        sql.append("GROUP BY detection_uuid ");
        if (!ofAllTaps.isEmpty()) {
            sql.append("HAVING ").append(String.join(" AND ", ofAllTaps)).append(" ");
        }

        return sql.toString();
    }

    private static <T extends SqlStatement<T>> T bindCovered(T query,
                                                             BanditExclusions.Exclusion exclusion,
                                                             List<UUID> taps) {
        BanditExclusions.Criteria criteria = exclusion.criteria();

        query.bindList("taps", taps).bindList("known_sources", KNOWN_SOURCES);

        if (exclusion.enabled()) {
            query.bind("covered_applied_by", exclusion.appliedBy());
        }

        if (criteria.banditId() != null) {
            query.bind("covered_bandit_source", criteria.banditSource().name())
                    .bind("covered_bandit_id", criteria.banditId());
        }

        if (criteria.bssid() != null) {
            query.bind("covered_bssid", criteria.bssid().toUpperCase());
        }

        if (criteria.ssid() != null) {
            query.bind("covered_ssid", criteria.ssid());
        }

        if (criteria.fingerprint() != null) {
            query.bind("covered_fingerprint", criteria.fingerprint());
        }

        if (criteria.deviceId() != null) {
            query.bind("covered_device_id", criteria.deviceId());
        }

        return query;
    }

    public Map<UUID, Stored> findStored(Collection<UUID> uuids, List<UUID> taps) {
        if (uuids.isEmpty() || taps.isEmpty()) {
            return Map.of();
        }

        Map<UUID, Stored> stored = new HashMap<>();
        nzyme.getDatabase().useHandle(handle ->
                handle.createQuery("SELECT detection_uuid, last_seen, to_jsonb(ssids) AS ssids, " +
                                "to_jsonb(fingerprints) AS fingerprints, evidence FROM dot11_bandit_detections " +
                                "WHERE detection_uuid IN (<uuids>) AND tap_uuid IN (<taps>) " +
                                "AND bandit_source IN (<known_sources>)")
                        .bindList("uuids", uuids)
                        .bindList("taps", taps)
                        .bindList("known_sources", KNOWN_SOURCES)
                        .map((rs, ctx) -> new Stored(
                                new DateTime(rs.getTimestamp("last_seen")),
                                new HashSet<>(read(rs.getString("ssids"), new TypeReference<List<String>>() { },
                                        List.of())),
                                fingerprints(rs)
                        ).addedTo(stored, UUID.fromString(rs.getString("detection_uuid"))))
                        .list()
        );

        return stored;
    }

    public int delete(TimeRange timeRange, Filters filters, List<UUID> taps) {
        if (taps.isEmpty()) {
            return 0;
        }

        FilterSqlFragment filterFragment = FilterSql.generate(filters, new BanditDetectionFilters());

        return StatementTimeLimit.runPlannedForItsValues(nzyme.getDatabase(), LIST_TIME_LIMIT_MS, handle ->
                bindScope(handle.createQuery("WITH deleted AS (DELETE FROM dot11_bandit_detections WHERE id IN (" +
                        LOCKED_IN_KEY_ORDER_SQL + SCOPE_SQL + filterFragment.whereSql() + " " +
                        KEY_ORDER_FOR_UPDATE_SQL + ") RETURNING detection_uuid) " +
                        "SELECT COUNT(DISTINCT detection_uuid) FROM deleted"), timeRange, taps, filterFragment)
                        .mapTo(Integer.class)
                        .one()
        );
    }

    private static <T extends SqlStatement<T>> T bindScope(T query,
                                                           TimeRange timeRange,
                                                           List<UUID> taps,
                                                           FilterSqlFragment filterFragment) {
        return query.bind("tr_from", timeRange.from())
                .bind("tr_to", timeRange.to())
                .bindList("taps", taps)
                .bindList("known_sources", KNOWN_SOURCES)
                .bindMap(filterFragment.bindings());
    }

    // Only the fingerprints of the highest level are stored, a rule can have matched one of another level.
    private static Set<String> fingerprints(ResultSet rs) throws SQLException {
        Set<String> fingerprints = new HashSet<>(
                read(rs.getString("fingerprints"), new TypeReference<List<String>>() { }, List.of()));
        for (BanditMatcher.Evidence evidence : read(rs.getString("evidence"),
                new TypeReference<List<BanditMatcher.Evidence>>() { }, List.<BanditMatcher.Evidence>of())) {
            if (evidence.observed() != null && BanditObservable.ofKey(evidence.observable())
                    .map(BanditObservable::isFingerprint).orElse(false)) {
                fingerprints.add(evidence.observed());
            }
        }

        return fingerprints;
    }

    private static Detection detection(ResultSet rs) throws SQLException {
        int signalStrength = rs.getInt("signal_strength");
        boolean noSignalStrength = rs.wasNull();

        return new Detection(
                UUID.fromString(rs.getString("detection_uuid")),
                BanditSource.valueOf(rs.getString("bandit_source")),
                rs.getString("bandit_id"),
                rs.getString("bandit_name"),
                rs.getString("bssid"),
                rs.getString("device_id").isEmpty() ? null : rs.getString("device_id"),
                rs.getString("device_name"),
                rs.getString("rule_id"),
                read(rs.getString("ssids"), new TypeReference<List<String>>() { }, List.of()),
                new DateTime(rs.getTimestamp("first_seen")),
                new DateTime(rs.getTimestamp("last_seen")),
                rs.getInt("tap_count"),
                noSignalStrength ? null : signalStrength
        );
    }

    private static Sighting sighting(ResultSet rs) throws SQLException {
        int signalStrength = rs.getInt("signal_strength");
        boolean noSignalStrength = rs.wasNull();

        return new Sighting(
                UUID.fromString(rs.getString("tap_uuid")),
                rs.getString("bandit_name"),
                rs.getString("rule_id"),
                read(rs.getString("evidence"), new TypeReference<List<BanditMatcher.Evidence>>() { }, List.of()),
                strings(rs.getArray("ssids")),
                strings(rs.getArray("fingerprints")),
                read(rs.getString("details"), new TypeReference<Map<String, String>>() { }, Map.of()),
                noSignalStrength ? null : signalStrength,
                new DateTime(rs.getTimestamp("first_seen")),
                new DateTime(rs.getTimestamp("last_seen"))
        );
    }

    private static List<String> strings(@Nullable Array array) throws SQLException {
        return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
    }

    private static <T> T read(@Nullable String json, TypeReference<T> type, T fallback) {
        if (json == null) {
            return fallback;
        }

        try {
            return OM.readValue(json, type);
        } catch (Exception e) {
            return fallback;
        }
    }

}
