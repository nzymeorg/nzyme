package app.nzyme.core.assets;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.profile.AssetProfileBatch;
import app.nzyme.core.database.DataCategory;
import app.nzyme.core.database.DatabaseTools;
import app.nzyme.core.database.StatementTimeLimit;
import app.nzyme.core.ethernet.ndp.NDP;
import app.nzyme.core.tables.ethernet.DHCPTable;
import app.nzyme.core.util.MetricNames;
import com.codahale.metrics.Timer;
import org.jdbi.v3.core.statement.PreparedBatch;
import org.joda.time.DateTime;
import org.joda.time.Duration;

import java.util.List;
import java.util.UUID;

/*
 * The number of active assets is recorded once a minute, from what is stored at that moment. What a tap delivers
 * late is not part of it, and nothing is recorded while the node is not running. This counts again for a time that
 * has passed, from what the taps recorded.
 */
public class ActiveAssetHistory {

    public static final Duration STEP = Duration.standardMinutes(30);

    /*
     * Sessions that ended up to this long after a step are read by the time they ended. The ones that went on are
     * read from the index of long sessions, which holds every session of more than 30 minutes, so this must not
     * be less.
     */
    private static final Duration LOOKAHEAD = Duration.standardMinutes(30);

    private static final int STATEMENT_TIMEOUT_MS = 15_000;

    private static final long MINUTE_MS = 60_000;

    /*
     * The same rows that register an asset as seen when a tap report is stored. Sessions and transactions count as
     * seen from their first to their last packet. They are selected by their last packet, which is a bounded range
     * of an index. A condition on the first packet would have the database read everything before it, except in
     * the index of long sessions, which is small.
     *
     * All rows of a MAC address that end in the same half hour are one row here. That loses nothing as long as the
     * half hour is not longer than the time an asset stays active: each of them still counted at the end of the
     * latest one.
     *
     * The rows are grouped before the assets are looked up. With a wrong estimate of the assets of a tenant, the
     * database otherwise reads the tables once per asset.
     */
    private static final String SIGHTINGS = "WITH seen AS MATERIALIZED (" +
            "SELECT s.mac, MIN(s.seen_from) AS seen_from, MAX(s.seen_until) AS seen_until FROM (" +
            "SELECT ethernet_source_mac AS mac, timestamp AS seen_from, timestamp AS seen_until FROM arp_packets " +
            "WHERE tap_uuid IN (<taps>) AND timestamp >= :lookback AND timestamp <= :until " +
            "UNION ALL " +
            "SELECT source_mac, start_time, most_recent_segment_time FROM l4_sessions " +
            "WHERE tap_uuid IN (<taps>) AND most_recent_segment_time >= :lookback " +
            "AND most_recent_segment_time <= :lookahead AND source_mac IS NOT NULL " +
            "UNION ALL " +
            "SELECT source_mac, start_time, most_recent_segment_time FROM l4_sessions " +
            "WHERE tap_uuid IN (<taps>) AND most_recent_segment_time > :lookahead AND start_time <= :until " +
            "AND most_recent_segment_time - start_time > interval '30 minutes' AND source_mac IS NOT NULL " +
            "UNION ALL " +
            "SELECT source_mac, first_seen, last_seen FROM ndp_messages " +
            "WHERE tap_uuid IN (<taps>) AND last_seen >= :lookback AND last_seen <= :lookahead " +
            "AND hop_limit = 255 AND message_type IN (<ndp_message_types>) AND source_mac IS NOT NULL " +
            "UNION ALL " +
            "SELECT source_mac, first_seen, last_seen FROM ndp_router_advertisements " +
            "WHERE tap_uuid IN (<taps>) AND last_seen >= :lookback AND last_seen <= :lookahead " +
            "AND hop_limit = 255 AND source_mac IS NOT NULL " +
            "UNION ALL " +
            "SELECT client_mac, first_packet, latest_packet FROM dhcp_transactions " +
            "WHERE tap_uuid IN (<taps>) AND latest_packet >= :lookback AND latest_packet <= :lookahead " +
            "AND (ip_version = 4 OR (transaction_type IN (<dhcp6_transaction_types>) " +
            "AND NOT COALESCE(notes, '[]'::jsonb) @> '[\"Relayed\"]'::jsonb))" +
            ") AS s WHERE s.mac <> '" + AssetProfileBatch.NULL_MAC + "' " +
            "GROUP BY s.mac, date_bin(:bin::interval, s.seen_until, :lookback)) " +
            "SELECT seen.mac, seen.seen_from, seen.seen_until FROM seen WHERE EXISTS (SELECT 1 FROM assets AS a " +
            "WHERE a.organization_id = :organization_id AND a.tenant_id = :tenant_id AND a.mac = seen.mac) " +
            "ORDER BY seen.mac";

    private final NzymeNode nzyme;
    private final Timer rebuildTimer;

    public ActiveAssetHistory(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.rebuildTimer = nzyme.getMetrics().timer(MetricNames.ACTIVE_ASSET_HISTORY_REBUILD_TIMER);
    }

    /*
     * Counts for every full minute of the given time. The counts of the regular runs stay, the readers take the
     * highest count of a time: more data can only make more assets active, never fewer.
     *
     * Throws TooMuchDataException if the taps recorded more than can be read in time.
     */
    public void rebuild(UUID organizationId, UUID tenantId, DateTime from, DateTime until) {
        if (until.isBefore(from)) {
            return;
        }

        // The minute the time starts in is counted too. No regular run may have reached it before the node stopped.
        long first = floorToMinute(from);
        int minutes = (int) ((until.getMillis() - first) / MINUTE_MS) + 1;

        long activeMs = Duration.standardMinutes(AssetManager.ACTIVE_ASSET_TIMEOUT_MINUTES).getMillis();
        DateTime lookback = new DateTime(first - activeMs);

        // Of a time that retention cleaning has reached, a part of the sightings is gone and the count too low.
        int retentionDays = DatabaseTools.getDataCategoryRetentionTimeDays(
                nzyme, DataCategory.ETHERNET_L4, organizationId, tenantId);
        if (lookback.isBefore(DateTime.now().minusDays(retentionDays))) {
            return;
        }

        List<UUID> taps = nzyme.getTapManager().findAllTapUuidsIncludingDeleted(organizationId, tenantId);
        if (taps.isEmpty()) {
            return;
        }

        try (Timer.Context ignored = rebuildTimer.time()) {
            StatementTimeLimit.run(nzyme.getDatabase(), STATEMENT_TIMEOUT_MS, handle -> {
                long[] counts = new long[minutes];
                Counter counter = new Counter(first, activeMs, counts);

                handle.createQuery(SIGHTINGS)
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("lookback", lookback)
                        .bind("until", until)
                        .bind("lookahead", until.plus(LOOKAHEAD))
                        .bind("bin", AssetManager.ACTIVE_ASSET_TIMEOUT_MINUTES + " minutes")
                        .bindList("taps", taps)
                        .bindList("ndp_message_types", NDP.MESSAGE_TYPES)
                        .bindList("dhcp6_transaction_types", DHCPTable.V6_TRANSACTION_TYPES)
                        .setFetchSize(1000)
                        .map((rs, ctx) -> new Sighting(rs.getString("mac"), rs.getTimestamp("seen_from").getTime(),
                                rs.getTimestamp("seen_until").getTime()))
                        .forEach(counter::add);
                counter.finish();

                // What an earlier pass over this time wrote. The regular runs write at the millisecond they run at.
                handle.createUpdate("DELETE FROM assets_statistics WHERE organization_id = :organization_id " +
                                "AND tenant_id = :tenant_id AND timestamp >= :from AND timestamp <= :until " +
                                "AND timestamp = date_trunc('minute', timestamp)")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("from", new DateTime(first))
                        .bind("until", until)
                        .execute();

                PreparedBatch batch = handle.prepareBatch("INSERT INTO assets_statistics(organization_id, " +
                        "tenant_id, asset_count, timestamp) VALUES(:organization_id, :tenant_id, :asset_count, " +
                        ":timestamp)");
                for (int minute = 0; minute < minutes; minute++) {
                    batch.bind("organization_id", organizationId)
                            .bind("tenant_id", tenantId)
                            .bind("asset_count", counts[minute])
                            .bind("timestamp", new DateTime(first + minute * MINUTE_MS))
                            .add();
                }
                batch.execute();

                return null;
            });
        }
    }

    public boolean hasCountOfEveryMinute(UUID organizationId, UUID tenantId, DateTime from, DateTime until) {
        long first = floorToMinute(from);
        long end = floorToMinute(until) + MINUTE_MS;

        long recorded = nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("SELECT COUNT(DISTINCT date_trunc('minute', timestamp)) FROM assets_statistics " +
                                "WHERE organization_id = :organization_id AND tenant_id = :tenant_id " +
                                "AND timestamp >= :first AND timestamp < :end")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("first", new DateTime(first))
                        .bind("end", new DateTime(end))
                        .mapTo(Long.class)
                        .one()
        );

        return recorded >= (end - first) / MINUTE_MS;
    }

    private static long floorToMinute(DateTime time) {
        return time.getMillis() - Math.floorMod(time.getMillis(), MINUTE_MS);
    }

    private record Sighting(String mac, long seenFrom, long seenUntil) { }

    // Takes the sightings in the order of their MAC addresses and counts each address once per minute.
    private static class Counter {

        private final long first;
        private final long activeMs;
        private final long[] counts;
        private final boolean[] active;

        private String mac;

        private Counter(long first, long activeMs, long[] counts) {
            this.first = first;
            this.activeMs = activeMs;
            this.counts = counts;
            this.active = new boolean[counts.length];
        }

        private void add(Sighting sighting) {
            if (!sighting.mac().equals(mac)) {
                finish();
                mac = sighting.mac();
            }

            long from = Math.max(0, Math.ceilDiv(sighting.seenFrom() - first, MINUTE_MS));
            long until = Math.min(active.length - 1, Math.floorDiv(sighting.seenUntil() + activeMs - first, MINUTE_MS));
            for (long minute = from; minute <= until; minute++) {
                active[(int) minute] = true;
            }
        }

        private void finish() {
            for (int minute = 0; minute < active.length; minute++) {
                if (active[minute]) {
                    counts[minute]++;
                    active[minute] = false;
                }
            }
        }

    }

}
