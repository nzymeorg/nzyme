package app.nzyme.core.assets.routers;

import app.nzyme.core.assets.AssetManager;

public record RouterEvidence(long gatewaySessions, long forwardedSessions, long nativeSessions, long unclaimedAddresses) {

    public static final int WINDOW_DAYS = 30;
    public static final long MIN_SESSIONS = 100;
    public static final long MIN_UNCLAIMED_ADDRESSES = 5;

    /*
     * A device that forwards for others carries their connections under its own MAC address, in both directions.
     * It is the gateway of others or the source of connections that crossed a hop before, more often than it is
     * the source of its own. Or it is the source of several addresses that it never claimed: that also finds a
     * router between two internal networks that forwards little TCP.
     */
    public boolean forwards() {
        long carried = Math.max(gatewaySessions, forwardedSessions);

        return (carried >= MIN_SESSIONS && carried > nativeSessions) || unclaimedAddresses >= MIN_UNCLAIMED_ADDRESSES;
    }

    /*
     * For a row of assets_ip_addresses and the asset of the row: if the address counts as an unclaimed one. Only
     * IPv4, because a device regularly sends from IPv6 addresses that no tap saw it claim by neighbor discovery.
     */
    public static String unclaimedAddress(String alias, String assetAlias) {
        return "family(" + alias + ".address) = 4 AND " + alias + ".last_seen >= " + assetAlias + ".last_seen - " +
                "make_interval(days => " + WINDOW_DAYS + ") AND NOT " + AssetManager.ipAddressClaimed(alias);
    }

}
