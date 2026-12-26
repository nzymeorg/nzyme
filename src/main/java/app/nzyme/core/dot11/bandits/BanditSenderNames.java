package app.nzyme.core.dot11.bandits;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.dot11.bandits.BanditSenders.Clock;
import app.nzyme.core.util.RandomNameGenerator;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import org.jdbi.v3.core.Handle;
import org.joda.time.DateTime;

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
import java.util.concurrent.TimeUnit;

/*
 * A sender is known by the value of its clock, which moves by seconds over days. A name is therefore kept with
 * every value the sender was seen at, a new one when it moved by more than MOVED_MS.
 */
public class BanditSenderNames {

    public static final int MAX_NAME_LENGTH = 64;
    public static final int MAX_STORED_CLOCKS = 10_000;

    private static final long MOVED_MS = 1000;
    private static final long TOLERANCE_MS = BanditSenders.TOLERANCE_SECONDS * 1000L;
    private static final int LAST_SEEN_STEP_MINUTES = 60;
    private static final int NAME_TRIES = 8;

    private final NzymeNode nzyme;
    private final RandomNameGenerator generator = new RandomNameGenerator();

    // Value: the report time the clock was last looked up for.
    private final Cache<String, Long> recentlySeen = CacheBuilder.newBuilder()
            .expireAfterWrite(5, TimeUnit.MINUTES)
            .maximumSize(100_000)
            .build();

    private record Named(long id, String name, long value, long lastSeen) { }

    private record Pair(long value, Named named, long distance) { }

    public BanditSenderNames(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public void seen(UUID organizationId,
                     UUID tenantId,
                     Collection<BanditDetections.ReportedSender> senders,
                     DateTime at) {
        record Group(String bssid, Clock clock) { }

        Map<Group, Set<Long>> valuesOfGroups = new TreeMap<>(
                Comparator.comparing(Group::bssid).thenComparing(Group::clock));
        for (BanditDetections.ReportedSender sender : senders) {
            valuesOfGroups.computeIfAbsent(new Group(sender.bssid(), sender.id().clock()), group -> new TreeSet<>())
                    .add(sender.id().value());
        }

        for (Map.Entry<Group, Set<Long>> group : valuesOfGroups.entrySet()) {
            Clock clock = group.getKey().clock();
            Set<Long> values = group.getValue();

            // The senders of a BSSID are looked up together, or a new one would take the name of one next to it.
            if (values.stream().allMatch(value -> lookedUp(tenantId, clock, value, at))) {
                continue;
            }

            boolean stored = nzyme.getDatabase()
                    .withHandle(handle -> follow(handle, organizationId, tenantId, clock, values, at)).isEmpty();

            if (!stored) {
                stored = nzyme.getDatabase().inTransaction(handle -> {
                    // Taps that report a new sender at the same time would give it a name each. A report does
                    // not wait for the lock, the next one of the tap stores the clock.
                    boolean locked = handle.createQuery("SELECT pg_try_advisory_xact_lock(hashtext(:key))")
                            .bind("key", "dot11_bandit_sender_names|" + tenantId)
                            .mapTo(Boolean.class)
                            .one();
                    if (!locked) {
                        return false;
                    }

                    Map<Long, Optional<String>> toStore = follow(handle, organizationId, tenantId, clock, values, at);
                    makeRoom(handle, organizationId, tenantId, toStore.size());
                    for (Map.Entry<Long, Optional<String>> value : toStore.entrySet()) {
                        insert(handle, organizationId, tenantId,
                                value.getValue().orElseGet(() -> uniqueName(handle, organizationId, tenantId)),
                                clock, value.getKey(), at);
                    }

                    return true;
                });
            }

            if (stored) {
                values.forEach(value -> recentlySeen.put(tenantId + "|" + clock + "|" + value, at.getMillis()));
            }
        }
    }

    private boolean lookedUp(UUID tenantId, Clock clock, long value, DateTime at) {
        Long lookedUpFor = recentlySeen.getIfPresent(tenantId + "|" + clock + "|" + value);

        // Late reports of days arrive within minutes. The time a name was last seen has to follow them.
        return lookedUpFor != null && at.getMillis() < lookedUpFor + TimeUnit.MINUTES.toMillis(LAST_SEEN_STEP_MINUTES);
    }

    /*
     * Gives every sender the nearest name that no other sender of the BSSID is nearer to. Returns the clock values
     * that have to be stored: with the name of a sender that moved, without one for a sender that has no name.
     */
    private Map<Long, Optional<String>> follow(Handle handle,
                                               UUID organizationId,
                                               UUID tenantId,
                                               Clock clock,
                                               Set<Long> values,
                                               DateTime at) {
        List<Pair> pairs = new ArrayList<>();
        for (long value : values) {
            for (Named named : near(handle, organizationId, tenantId, clock, value)) {
                pairs.add(new Pair(value, named, Math.abs(named.value() - value)));
            }
        }
        pairs.sort(Comparator.comparingLong(Pair::distance)
                .thenComparing(pair -> pair.named().id(), Comparator.reverseOrder())
                .thenComparingLong(Pair::value));

        Map<Long, Optional<String>> toStore = new TreeMap<>();
        values.forEach(value -> toStore.put(value, Optional.empty()));

        Set<Long> named = new HashSet<>();
        Set<String> taken = new HashSet<>();
        for (Pair pair : pairs) {
            if (named.contains(pair.value()) || taken.contains(pair.named().name())) {
                continue;
            }

            named.add(pair.value());
            taken.add(pair.named().name());

            if (pair.distance() > MOVED_MS) {
                toStore.put(pair.value(), Optional.of(pair.named().name()));
                continue;
            }

            toStore.remove(pair.value());
            if (pair.named().lastSeen() < at.minusMinutes(LAST_SEEN_STEP_MINUTES).getMillis()) {
                handle.createUpdate("UPDATE dot11_bandit_sender_names SET last_seen = GREATEST(last_seen, :at) " +
                                "WHERE id = :id")
                        .bind("id", pair.named().id())
                        .bind("at", at)
                        .execute();
            }
        }

        return toStore;
    }

    private List<Named> near(Handle handle, UUID organizationId, UUID tenantId, Clock clock, long value) {
        return handle.createQuery("SELECT id, name, clock_value, last_seen FROM dot11_bandit_sender_names " +
                        "WHERE organization_id = :organization_id AND tenant_id = :tenant_id AND clock = :clock " +
                        "AND clock_value BETWEEN :from AND :to")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("clock", clock.name())
                .bind("from", value - TOLERANCE_MS)
                .bind("to", value + TOLERANCE_MS)
                .map((rs, ctx) -> new Named(
                        rs.getLong("id"),
                        rs.getString("name"),
                        rs.getLong("clock_value"),
                        rs.getTimestamp("last_seen").getTime()
                ))
                .list();
    }

    public Map<BanditSenders.Id, String> find(UUID organizationId, UUID tenantId, List<BanditSenders.Id> senders) {
        if (senders.isEmpty()) {
            return Map.of();
        }

        List<BanditSenders.Id> distinct = senders.stream().distinct().toList();

        Map<BanditSenders.Id, String> names = new HashMap<>();
        nzyme.getDatabase().useHandle(handle ->
                handle.createQuery("SELECT s.clock, s.clock_value, (SELECT n.name " +
                                "FROM dot11_bandit_sender_names AS n " +
                                "WHERE n.organization_id = :organization_id AND n.tenant_id = :tenant_id " +
                                "AND n.clock = s.clock AND n.clock_value BETWEEN s.clock_value - :tolerance " +
                                "AND s.clock_value + :tolerance " +
                                "ORDER BY ABS(n.clock_value - s.clock_value) ASC, n.id DESC " +
                                "LIMIT 1) AS name FROM UNNEST(:clocks, :values) AS s(clock, clock_value)")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("tolerance", TOLERANCE_MS)
                        .bindArray("clocks", String.class, distinct.stream().map(id -> id.clock().name()).toList())
                        .bindArray("values", Long.class, distinct.stream().map(BanditSenders.Id::value).toList())
                        .map((rs, ctx) -> {
                            if (rs.getString("name") != null) {
                                names.put(new BanditSenders.Id(Clock.valueOf(rs.getString("clock")),
                                        rs.getLong("clock_value")), rs.getString("name"));
                            }
                            return true;
                        })
                        .list()
        );

        return names;
    }

    private void makeRoom(Handle handle, UUID organizationId, UUID tenantId, int clocks) {
        long held = handle.createQuery("SELECT COUNT(*) FROM dot11_bandit_sender_names " +
                        "WHERE organization_id = :organization_id AND tenant_id = :tenant_id")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .mapTo(Long.class)
                .one();

        if (held + clocks > MAX_STORED_CLOCKS) {
            handle.createUpdate("DELETE FROM dot11_bandit_sender_names WHERE id IN (" +
                            "SELECT id FROM dot11_bandit_sender_names " +
                            "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                            "ORDER BY last_seen ASC, id ASC LIMIT :excess)")
                    .bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .bind("excess", held + clocks - MAX_STORED_CLOCKS)
                    .execute();
        }
    }

    private void insert(Handle handle,
                        UUID organizationId,
                        UUID tenantId,
                        String name,
                        Clock clock,
                        long value,
                        DateTime at) {
        handle.createUpdate("INSERT INTO dot11_bandit_sender_names(organization_id, tenant_id, name, clock, " +
                        "clock_value, last_seen) VALUES(:organization_id, :tenant_id, :name, :clock, :clock_value, " +
                        ":at) ON CONFLICT (tenant_id, clock, clock_value) DO NOTHING")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("name", name)
                .bind("clock", clock.name())
                .bind("clock_value", value)
                .bind("at", at)
                .execute();
    }

    private String uniqueName(Handle handle, UUID organizationId, UUID tenantId) {
        for (int i = 0; i < NAME_TRIES; i++) {
            String candidate = generator.generate();
            boolean taken = handle.createQuery("SELECT EXISTS(SELECT 1 FROM dot11_bandit_sender_names " +
                            "WHERE organization_id = :organization_id AND tenant_id = :tenant_id AND name = :name)")
                    .bind("organization_id", organizationId)
                    .bind("tenant_id", tenantId)
                    .bind("name", candidate)
                    .mapTo(Boolean.class)
                    .one();

            if (!taken) {
                return candidate;
            }
        }

        return generator.generate() + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

}
