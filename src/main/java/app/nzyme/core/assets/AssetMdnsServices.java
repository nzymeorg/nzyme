package app.nzyme.core.assets;

import app.nzyme.core.NzymeNode;
import com.google.common.net.InetAddresses;
import jakarta.annotation.Nullable;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.joda.time.DateTime;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class AssetMdnsServices {

    public static final int MAX_INSTANCES_PER_SERVICE = 16;
    public static final int MAX_SERVICES_PER_ASSET = 200;

    public static final int MAX_NAME_LENGTH = 255;
    public static final int MAX_TXT_STRINGS = 64;
    public static final int MAX_TXT_STRING_LENGTH = 255;
    public static final int MAX_TXT_LENGTH = 4096;
    public static final long MAX_COUNT_PER_REPORT = 1_000_000;
    private static final long MAX_COUNT = 1_000_000_000_000_000L;
    private static final DateTime EARLIEST = new DateTime(0);

    private static final Pattern SERVICE_TYPE = Pattern.compile("^_[a-z0-9_-]{1,62}\\._(tcp|udp)$");

    private static final ObjectMapper OM = JsonMapper.builder().build();
    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() { };

    private final NzymeNode nzyme;

    public AssetMdnsServices(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    // An instance of "" stands for the service type alone.
    public record Announcement(String mac,
                               InetAddress address,
                               String serviceType,
                               String instance,
                               @Nullable String host,
                               @Nullable Integer port,
                               @Nullable List<String> txt,
                               long count,
                               DateTime firstSeen,
                               DateTime lastSeen) { }

    public record Entry(String serviceType,
                        @Nullable String instance,
                        @Nullable String host,
                        @Nullable Integer port,
                        @Nullable List<String> txt,
                        long count,
                        DateTime firstSeen,
                        DateTime lastSeen) { }

    private record Key(String mac, String serviceType, String instance) implements Comparable<Key> {
        private static final Comparator<Key> ORDER = Comparator.comparing(Key::mac)
                .thenComparing(Key::serviceType).thenComparing(Key::instance);

        @Override
        public int compareTo(Key other) {
            return ORDER.compare(this, other);
        }
    }

    private static final class Merged {
        @Nullable String host;
        @Nullable Integer port;
        @Nullable List<String> txt;
        long count;
        DateTime firstSeen;
        DateTime lastSeen;
        DateTime detailsSeen;
    }

    public static Optional<Announcement> announcement(@Nullable String mac,
                                                      @Nullable String address,
                                                      @Nullable String serviceType,
                                                      @Nullable String instance,
                                                      @Nullable String host,
                                                      @Nullable Integer port,
                                                      @Nullable List<String> txt,
                                                      long count,
                                                      @Nullable DateTime firstSeen,
                                                      @Nullable DateTime lastSeen,
                                                      DateTime reportedAt) {
        // A zone index is no part of an address that can be stored or claimed.
        if (mac == null || address == null || serviceType == null || firstSeen == null || lastSeen == null
                || address.contains("%")) {
            return Optional.empty();
        }

        // A time ahead of the report would outlast retention and keep later announcements from replacing it.
        if (lastSeen.isAfter(reportedAt)) {
            lastSeen = reportedAt;
        }

        // The database stores no time as far back as a broken clock can report one.
        if (firstSeen.isBefore(EARLIEST) || lastSeen.isBefore(EARLIEST)) {
            return Optional.empty();
        }

        InetAddress parsed;
        try {
            parsed = InetAddresses.forString(address);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }

        String type = serviceType.toLowerCase();
        if (!SERVICE_TYPE.matcher(type).matches()) {
            return Optional.empty();
        }

        String cleanedInstance = instance == null ? "" : printable(instance);
        if (cleanedInstance.length() > MAX_NAME_LENGTH) {
            return Optional.empty();
        }

        String cleanedHost = host == null ? null : printable(host);
        if (cleanedHost != null && (cleanedHost.isEmpty() || cleanedHost.length() > MAX_NAME_LENGTH)) {
            cleanedHost = null;
        }

        boolean bare = cleanedInstance.isEmpty();

        return Optional.of(new Announcement(
                mac.toUpperCase(),
                parsed,
                type,
                cleanedInstance,
                bare ? null : cleanedHost,
                bare || port == null || port < 0 || port > 65535 ? null : port,
                bare ? null : txt(txt),
                Math.min(Math.max(1, count), MAX_COUNT_PER_REPORT),
                firstSeen.isAfter(lastSeen) ? lastSeen : firstSeen,
                lastSeen
        ));
    }

    @Nullable
    private static List<String> txt(@Nullable List<String> strings) {
        if (strings == null) {
            return null;
        }

        List<String> result = new ArrayList<>();
        int length = 0;
        for (String string : strings) {
            if (string == null || result.size() >= MAX_TXT_STRINGS) {
                continue;
            }

            String cleaned = printable(string);
            if (cleaned.length() > MAX_TXT_STRING_LENGTH) {
                cleaned = cleaned.substring(0, MAX_TXT_STRING_LENGTH);
            }

            length += cleaned.length();
            if (cleaned.isEmpty() || length > MAX_TXT_LENGTH) {
                continue;
            }

            result.add(cleaned);
        }

        return result;
    }

    private static String printable(String value) {
        StringBuilder cleaned = new StringBuilder(value.length());
        value.codePoints().filter(c -> !Character.isISOControl(c) && !changesHowTextIsShown(c))
                .forEach(cleaned::appendCodePoint);

        return cleaned.toString().trim();
    }

    // Marks that turn the direction of text around or cannot be seen, and line separators.
    private static boolean changesHowTextIsShown(int c) {
        return c == 0x061C || c == 0x200B || c == 0x200E || c == 0x200F || (c >= 0x2028 && c <= 0x202E)
                || (c >= 0x2066 && c <= 0x2069) || c == 0xFEFF;
    }

    // Writes in key order, so that taps that report the same announcements do not lock each other out.
    public static Set<String> write(Handle handle, UUID organizationId, UUID tenantId,
                                    Collection<Announcement> announcements) {
        TreeMap<Key, Merged> merged = new TreeMap<>();
        for (Announcement a : announcements) {
            Merged m = merged.computeIfAbsent(new Key(a.mac(), a.serviceType(), a.instance()), k -> new Merged());

            m.count = Math.min(m.count + a.count(), MAX_COUNT_PER_REPORT);
            m.firstSeen = m.firstSeen == null || a.firstSeen().isBefore(m.firstSeen) ? a.firstSeen() : m.firstSeen;
            m.lastSeen = m.lastSeen == null || a.lastSeen().isAfter(m.lastSeen) ? a.lastSeen() : m.lastSeen;

            boolean later = m.detailsSeen == null || !a.lastSeen().isBefore(m.detailsSeen);
            if (a.host() != null && (m.host == null || later)) {
                m.host = a.host();
            }
            if (a.port() != null && (m.port == null || later)) {
                m.port = a.port();
            }
            // An empty TXT record does not take back the strings of an earlier one.
            if (a.txt() != null && (m.txt == null || (later && !(a.txt().isEmpty() && !m.txt.isEmpty())))) {
                m.txt = a.txt();
            }
            if (later) {
                m.detailsSeen = a.lastSeen();
            }
        }

        if (merged.isEmpty()) {
            return Set.of();
        }

        Set<String> macs = new TreeSet<>();
        for (Key key : merged.keySet()) {
            macs.add(key.mac());
        }

        record Known(boolean hasTxt, boolean hasHost, DateTime lastSeen) { }

        Map<Key, Known> known = new TreeMap<>();
        handle.createQuery("SELECT mac, service_type, instance, txt IS NOT NULL AS has_txt, " +
                        "host IS NOT NULL AS has_host, last_seen " +
                        "FROM assets_mdns_services WHERE organization_id = :organization_id " +
                        "AND tenant_id = :tenant_id AND mac IN (<macs>)")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bindList("macs", new ArrayList<>(macs))
                .map((rs, ctx) -> Map.entry(
                        new Key(rs.getString("mac"), rs.getString("service_type"), rs.getString("instance")),
                        new Known(rs.getBoolean("has_txt"), rs.getBoolean("has_host"),
                                new DateTime(rs.getTimestamp("last_seen")))))
                .forEach(e -> known.put(e.getKey(), e.getValue()));

        Set<Key> fitting = fitting(merged, known.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().lastSeen())));

        // A report can arrive late: details only replace those of an announcement that was not seen after them.
        PreparedBatch batch = handle.prepareBatch("INSERT INTO assets_mdns_services(organization_id, tenant_id, mac, " +
                "service_type, instance, host, port, txt, count, first_seen, last_seen) VALUES(:organization_id, " +
                ":tenant_id, :mac, :service_type, :instance, :host, :port, :txt::jsonb, :count, :first_seen, :last_seen) " +
                "ON CONFLICT (organization_id, tenant_id, mac, service_type, instance) DO UPDATE SET " +
                "host = CASE WHEN EXCLUDED.host IS NOT NULL AND EXCLUDED.last_seen >= assets_mdns_services.last_seen " +
                "THEN EXCLUDED.host ELSE COALESCE(assets_mdns_services.host, EXCLUDED.host) END, " +
                "port = CASE WHEN EXCLUDED.port IS NOT NULL AND EXCLUDED.last_seen >= assets_mdns_services.last_seen " +
                "THEN EXCLUDED.port ELSE COALESCE(assets_mdns_services.port, EXCLUDED.port) END, " +
                "txt = CASE WHEN EXCLUDED.txt IS NOT NULL AND EXCLUDED.last_seen >= assets_mdns_services.last_seen " +
                "AND NOT (EXCLUDED.txt = '[]'::jsonb AND COALESCE(assets_mdns_services.txt, '[]'::jsonb) <> '[]'::jsonb) " +
                "THEN EXCLUDED.txt ELSE COALESCE(assets_mdns_services.txt, EXCLUDED.txt) END, " +
                "count = LEAST(assets_mdns_services.count + EXCLUDED.count, :max_count), " +
                "first_seen = LEAST(assets_mdns_services.first_seen, EXCLUDED.first_seen), " +
                "last_seen = GREATEST(assets_mdns_services.last_seen, EXCLUDED.last_seen)");

        Set<String> news = new TreeSet<>();
        Set<String> grown = new TreeSet<>();
        for (Map.Entry<Key, Merged> entry : merged.entrySet()) {
            Key key = entry.getKey();
            Merged m = entry.getValue();

            Known row = known.get(key);
            if (row == null) {
                if (!fitting.contains(key)) {
                    continue;
                }

                news.add(key.mac());
                grown.add(key.mac());
            } else if ((!row.hasTxt() && m.txt != null) || (!row.hasHost() && m.host != null)) {
                news.add(key.mac());
            }

            batch.bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .bind("mac", key.mac())
                    .bind("service_type", key.serviceType())
                    .bind("instance", key.instance())
                    .bind("host", m.host)
                    .bind("port", m.port)
                    .bind("txt", m.txt == null ? null : OM.writeValueAsString(m.txt))
                    .bind("count", m.count)
                    .bind("max_count", MAX_COUNT)
                    .bind("first_seen", m.firstSeen)
                    .bind("last_seen", m.lastSeen)
                    .add();
        }
        if (batch.size() > 0) {
            batch.execute();
        }

        if (!grown.isEmpty()) {
            evict(handle, organizationId, tenantId, grown);
        }

        return news;
    }

    /*
     * The new entries that would not be evicted right after they were written. A device that announces more
     * instances of a service than are kept, like a print server, would otherwise replace all of them with every
     * report, and each time look like it announced something new.
     */
    private static Set<Key> fitting(TreeMap<Key, Merged> reported, Map<Key, DateTime> known) {
        record Candidate(Key key, DateTime lastSeen, boolean isNew) { }

        Map<String, List<Candidate>> byService = new HashMap<>();
        for (Map.Entry<Key, DateTime> row : known.entrySet()) {
            Merged again = reported.get(row.getKey());
            DateTime lastSeen = again != null && again.lastSeen.isAfter(row.getValue()) ? again.lastSeen : row.getValue();
            byService.computeIfAbsent(row.getKey().mac() + "|" + row.getKey().serviceType(), k -> new ArrayList<>())
                    .add(new Candidate(row.getKey(), lastSeen, false));
        }
        for (Map.Entry<Key, Merged> row : reported.entrySet()) {
            if (!known.containsKey(row.getKey())) {
                byService.computeIfAbsent(row.getKey().mac() + "|" + row.getKey().serviceType(), k -> new ArrayList<>())
                        .add(new Candidate(row.getKey(), row.getValue().lastSeen, true));
            }
        }

        Set<Key> fitting = new HashSet<>();
        for (List<Candidate> candidates : byService.values()) {
            candidates.sort(Comparator.comparing(Candidate::lastSeen).reversed()
                    .thenComparing(Candidate::isNew)
                    .thenComparing(Candidate::key));

            for (int i = 0; i < Math.min(candidates.size(), MAX_INSTANCES_PER_SERVICE); i++) {
                if (candidates.get(i).isNew()) {
                    fitting.add(candidates.get(i).key());
                }
            }
        }

        return fitting;
    }

    // A row that another report is writing right now is left alone: waiting for it could deadlock the two.
    private static void evict(Handle handle, UUID organizationId, UUID tenantId, Set<String> macs) {
        handle.createUpdate("DELETE FROM assets_mdns_services WHERE id IN (" +
                        "SELECT s.id FROM assets_mdns_services AS s WHERE s.id IN (" +
                        "SELECT ranked.id FROM (SELECT id, " +
                        "ROW_NUMBER() OVER (PARTITION BY mac, service_type ORDER BY last_seen DESC, id ASC) AS in_service, " +
                        "ROW_NUMBER() OVER (PARTITION BY mac ORDER BY last_seen DESC, id ASC) AS in_asset " +
                        "FROM assets_mdns_services WHERE organization_id = :organization_id " +
                        "AND tenant_id = :tenant_id AND mac IN (<macs>)) AS ranked " +
                        "WHERE ranked.in_service > :max_instances OR ranked.in_asset > :max_services) " +
                        "FOR UPDATE OF s SKIP LOCKED)")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bindList("macs", new ArrayList<>(macs))
                .bind("max_instances", MAX_INSTANCES_PER_SERVICE)
                .bind("max_services", MAX_SERVICES_PER_ASSET)
                .execute();
    }

    public List<Entry> findAllOfAsset(UUID organizationId, UUID tenantId, String mac) {
        return nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT service_type, instance, host, port, txt::text AS txt, count, first_seen, " +
                                "last_seen FROM assets_mdns_services WHERE organization_id = :organization_id " +
                                "AND tenant_id = :tenant_id AND mac = :mac " +
                                "ORDER BY service_type ASC, last_seen DESC, instance ASC LIMIT :limit")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("mac", mac)
                        .bind("limit", MAX_SERVICES_PER_ASSET)
                        .map((rs, ctx) -> new Entry(
                                rs.getString("service_type"),
                                rs.getString("instance").isEmpty() ? null : rs.getString("instance"),
                                rs.getString("host"),
                                (Integer) rs.getObject("port"),
                                txt(rs.getString("txt")),
                                rs.getLong("count"),
                                new DateTime(rs.getTimestamp("first_seen")),
                                new DateTime(rs.getTimestamp("last_seen"))))
                        .list()
        );
    }

    @Nullable
    public static List<String> txt(@Nullable String json) {
        return json == null ? null : OM.readValue(json, STRINGS);
    }

}
