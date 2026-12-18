package app.nzyme.core.dot11;

import org.testng.annotations.Test;

import static org.testng.Assert.*;

public class KnownNetworkBulkActionTest {

    @Test
    public void testTenantScope() {
        assertEquals(Dot11.KnownNetworkBulkAction.APPROVE.sql("dot11_known_networks"),
                "UPDATE dot11_known_networks SET is_approved = true WHERE id IN (SELECT id FROM dot11_known_networks " +
                        "WHERE uuid IN (<uuids>) AND organization_id = :organization_id AND tenant_id = :tenant_id " +
                        "AND NOT is_approved AND NOT is_ignored ORDER BY id FOR UPDATE)");
    }

    @Test
    public void testCustomScope() {
        assertEquals(Dot11.KnownNetworkBulkAction.REVOKE.sql("dot11_known_clients", "monitored_network_id = :monitored_network_id"),
                "UPDATE dot11_known_clients SET is_approved = false WHERE id IN (SELECT id FROM dot11_known_clients " +
                        "WHERE uuid IN (<uuids>) AND monitored_network_id = :monitored_network_id " +
                        "AND is_approved ORDER BY id FOR UPDATE)");
    }

    @Test
    public void testDeleteHasNoStateCondition() {
        assertEquals(Dot11.KnownNetworkBulkAction.DELETE.sql("dot11_known_clients", "monitored_network_id = :monitored_network_id"),
                "DELETE FROM dot11_known_clients WHERE id IN (SELECT id FROM dot11_known_clients " +
                        "WHERE uuid IN (<uuids>) AND monitored_network_id = :monitored_network_id  ORDER BY id FOR UPDATE)");
    }

}
