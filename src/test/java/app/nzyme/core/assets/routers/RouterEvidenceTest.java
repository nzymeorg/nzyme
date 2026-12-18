package app.nzyme.core.assets.routers;

import org.testng.annotations.Test;

import static org.testng.Assert.assertFalse;
import static org.testng.Assert.assertTrue;

public class RouterEvidenceTest {

    @Test
    public void testGatewayOfOthersForwards() {
        assertTrue(new RouterEvidence(RouterEvidence.MIN_SESSIONS, 0, 0, 0).forwards());
        assertTrue(new RouterEvidence(5000, 0, 4999, 0).forwards());
    }

    @Test
    public void testSourceOfForwardedConnectionsForwards() {
        assertTrue(new RouterEvidence(0, RouterEvidence.MIN_SESSIONS, 0, 0).forwards());
        assertTrue(new RouterEvidence(20, 300, 299, 0).forwards());
    }

    @Test
    public void testFewCarriedSessionsDoNotForward() {
        assertFalse(new RouterEvidence(RouterEvidence.MIN_SESSIONS - 1, RouterEvidence.MIN_SESSIONS - 1, 0, 0).forwards());
    }

    @Test
    public void testMoreOwnSessionsThanCarriedDoNotForward() {
        assertFalse(new RouterEvidence(500, 200, 500, 0).forwards());
        assertFalse(new RouterEvidence(200, 500, 501, 0).forwards());
    }

    @Test
    public void testUnclaimedAddressesForwardWithoutSessions() {
        assertTrue(new RouterEvidence(0, 0, 0, RouterEvidence.MIN_UNCLAIMED_ADDRESSES).forwards());
        assertTrue(new RouterEvidence(0, 0, 10000, RouterEvidence.MIN_UNCLAIMED_ADDRESSES).forwards());
    }

    @Test
    public void testFewUnclaimedAddressesDoNotForward() {
        assertFalse(new RouterEvidence(0, 0, 0, RouterEvidence.MIN_UNCLAIMED_ADDRESSES - 1).forwards());
        assertFalse(new RouterEvidence(0, 0, 0, 0).forwards());
    }

    @Test
    public void testUnclaimedAddressIsAnIpv4AddressWithoutClaimInTheWindow() {
        String sql = RouterEvidence.unclaimedAddress("i", "a");

        assertTrue(sql.contains("family(i.address) = 4"));
        assertTrue(sql.contains("i.last_seen >= a.last_seen - make_interval(days => " + RouterEvidence.WINDOW_DAYS + ")"));
        assertTrue(sql.contains("NOT EXISTS (SELECT 1 FROM assets_ip_addresses AS claim WHERE claim.asset_id = i.asset_id"));
    }

}
