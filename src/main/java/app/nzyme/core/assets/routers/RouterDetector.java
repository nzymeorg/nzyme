package app.nzyme.core.assets.routers;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.profile.AssetAttributeDimension;
import app.nzyme.core.assets.profile.AssetRole;
import app.nzyme.core.assets.tags.AssetTags;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdbi.v3.core.Handle;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class RouterDetector {

    private static final Logger LOG = LogManager.getLogger(RouterDetector.class);

    private record Candidate(long assetId, RouterEvidence evidence) { }

    private final NzymeNode nzyme;

    public RouterDetector(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public void runForTenant(UUID organizationId, UUID tenantId) {
        boolean changed = nzyme.getDatabase().inTransaction(handle -> {
            // All nodes of a cluster run this detector. Another node that finds the lock taken skips the run.
            boolean locked = handle.createQuery("SELECT pg_try_advisory_xact_lock(hashtext(:key))")
                    .bind("key", "router_detection:" + organizationId + ":" + tenantId)
                    .mapTo(Boolean.class)
                    .one();

            if (!locked) {
                LOG.debug("Router detection for tenant [{}/{}] is running on another node. Skipping.",
                        organizationId, tenantId);
                return false;
            }

            List<Long> routers = new ArrayList<>();
            for (Candidate candidate : candidates(handle, organizationId, tenantId)) {
                if (candidate.evidence().forwards()) {
                    routers.add(candidate.assetId());
                }
            }

            return nzyme.getAssetsManager().tags()
                    .assignManaged(handle, organizationId, tenantId, AssetTags.Managed.ROUTER, routers);
        });

        if (changed) {
            nzyme.getEthernet().segmentation().invalidateResolver(organizationId, tenantId);
        }
    }

    // Only the assets that reach one of the thresholds. The rule itself is applied to what is read.
    private List<Candidate> candidates(Handle handle, UUID organizationId, UUID tenantId) {
        return handle.createQuery("SELECT a.id, COALESCE(s.gateway, 0) AS gateway, " +
                        "COALESCE(s.forwarded, 0) AS forwarded, COALESCE(s.native, 0) AS native, " +
                        "COALESCE(u.unclaimed, 0) AS unclaimed FROM assets AS a " +
                        "LEFT JOIN (SELECT at.mac, " +
                        "SUM(at.count) FILTER (WHERE at.dimension = :role) AS gateway, " +
                        "SUM(at.count) FILTER (WHERE at.dimension = :forwarded) AS forwarded, " +
                        "SUM(at.count) FILTER (WHERE at.dimension = :native) AS native " +
                        "FROM assets_attributes AS at JOIN assets AS o ON o.organization_id = at.organization_id " +
                        "AND o.tenant_id = at.tenant_id AND o.mac = at.mac " +
                        "WHERE at.organization_id = :organization_id AND at.tenant_id = :tenant_id " +
                        "AND ((at.dimension = :role AND at.value = :gateway) " +
                        "OR at.dimension IN (:forwarded, :native)) " +
                        "AND at.last_seen >= o.last_seen - make_interval(days => :window_days) " +
                        "GROUP BY at.mac) AS s ON s.mac = a.mac " +
                        "LEFT JOIN (SELECT i.asset_id, COUNT(DISTINCT i.address) AS unclaimed " +
                        "FROM assets_ip_addresses AS i JOIN assets AS o ON o.id = i.asset_id " +
                        "WHERE o.organization_id = :organization_id AND o.tenant_id = :tenant_id " +
                        "AND " + RouterEvidence.unclaimedAddress("i", "o") +
                        "GROUP BY i.asset_id) AS u ON u.asset_id = a.id " +
                        "WHERE a.organization_id = :organization_id AND a.tenant_id = :tenant_id " +
                        "AND (GREATEST(COALESCE(s.gateway, 0), COALESCE(s.forwarded, 0)) >= :min_sessions " +
                        "OR COALESCE(u.unclaimed, 0) >= :min_unclaimed_addresses)")
                .bind("organization_id", organizationId)
                .bind("tenant_id", tenantId)
                .bind("role", AssetAttributeDimension.ROLE.name())
                .bind("gateway", AssetRole.GATEWAY.name())
                .bind("forwarded", AssetAttributeDimension.TCP_FINGERPRINT_FORWARDED.name())
                .bind("native", AssetAttributeDimension.TCP_FINGERPRINT.name())
                .bind("window_days", RouterEvidence.WINDOW_DAYS)
                .bind("min_sessions", RouterEvidence.MIN_SESSIONS)
                .bind("min_unclaimed_addresses", RouterEvidence.MIN_UNCLAIMED_ADDRESSES)
                .map((rs, ctx) -> new Candidate(rs.getLong("id"), new RouterEvidence(rs.getLong("gateway"),
                        rs.getLong("forwarded"), rs.getLong("native"), rs.getLong("unclaimed"))))
                .list();
    }

}
