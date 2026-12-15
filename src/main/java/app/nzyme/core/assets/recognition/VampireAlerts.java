package app.nzyme.core.assets.recognition;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.AssetManager;
import app.nzyme.core.assets.recognition.db.RecognitionExclusionEntry;
import app.nzyme.core.detection.alerts.AlertOrigin;
import app.nzyme.core.detection.alerts.DetectionType;
import app.nzyme.plugin.Subsystem;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;

import java.util.*;

public class VampireAlerts {

    private static final Logger LOG = LogManager.getLogger(VampireAlerts.class);

    public static final int MAX_PER_RUN = 500;
    // Alerts stay active for five minutes after they were last raised.
    private static final int RECHECK_SECONDS = 150;
    private static final int TAP_LOOKBACK_MINUTES = 30;

    private final NzymeNode nzyme;
    private final DeviceRecognition recognition;

    public VampireAlerts(NzymeNode nzyme, DeviceRecognition recognition) {
        this.nzyme = nzyme;
        this.recognition = recognition;
    }

    private record Sighting(String mac, UUID assetUuid, String definitionId, String definitionName, String categoryId,
                            String categoryName, String vendor, List<String> ancestorIds, int score) { }

    public int runForTenant(UUID organizationId, UUID tenantId, long deadlineMillis) {
        RecognitionSettings.TenantSettings settings = recognition.settings().load(organizationId, tenantId);
        if (!settings.anyAlerting()) {
            return 0;
        }

        // Until all are looked at: alerts that are not raised again in time would end and start over.
        int raised = 0;
        while (System.currentTimeMillis() < deadlineMillis) {
            Optional<Integer> of = raiseNext(organizationId, tenantId, settings);
            if (of.isEmpty()) {
                break;
            }
            raised += of.get();
        }

        return raised;
    }

    private Optional<Integer> raiseNext(UUID organizationId, UUID tenantId, RecognitionSettings.TenantSettings settings) {

        // Claimed by setting the time, so that another node does not raise the same alerts in the same minute.
        List<Sighting> sightings = nzyme.getDatabase().withHandle(handle ->
                handle.createQuery("UPDATE assets_recognitions AS r SET alert_checked_at = NOW() FROM assets AS a " +
                                "WHERE a.organization_id = r.organization_id AND a.tenant_id = r.tenant_id " +
                                "AND a.mac = r.mac AND r.id IN (SELECT c.id FROM assets_recognitions AS c " +
                                "JOIN assets AS a ON a.organization_id = c.organization_id " +
                                "AND a.tenant_id = c.tenant_id AND a.mac = c.mac " +
                                "WHERE c.organization_id = :organization_id AND c.tenant_id = :tenant_id " +
                                "AND c.ended_at IS NULL AND c.vampire AND " + AssetManager.ACTIVE_CONDITION + " " +
                                "AND (c.alert_checked_at IS NULL OR c.alert_checked_at < NOW() - " +
                                "make_interval(secs => :recheck_seconds)) " +
                                "ORDER BY c.alert_checked_at ASC NULLS FIRST LIMIT :limit FOR UPDATE OF c SKIP LOCKED) " +
                                "RETURNING r.mac, a.uuid AS asset_uuid, r.definition_id, r.definition_name, " +
                                "r.category_id, r.category_name, r.vendor, r.ancestor_ids, r.score")
                        .bind("organization_id", organizationId)
                        .bind("tenant_id", tenantId)
                        .bind("recheck_seconds", RECHECK_SECONDS)
                        .bind("limit", MAX_PER_RUN)
                        .map((rs, ctx) -> new Sighting(rs.getString("mac"), UUID.fromString(rs.getString("asset_uuid")),
                                rs.getString("definition_id"), rs.getString("definition_name"),
                                rs.getString("category_id"), rs.getString("category_name"), rs.getString("vendor"),
                                RecognitionExclusions.strings(rs.getString("ancestor_ids")), rs.getInt("score")))
                        .list()
        );

        if (sightings.isEmpty()) {
            return Optional.empty();
        }

        List<Sighting> alerting = new ArrayList<>();
        boolean needsNetworks = false;
        for (Sighting sighting : sightings) {
            RecognitionSettings.Alerting setting = settings.alerting(sighting.definitionId(), sighting.categoryId());
            if (setting.enabled()) {
                alerting.add(sighting);
                needsNetworks |= setting.scope() == RecognitionSettings.AlertScope.SEGMENTS;
            }
        }

        if (alerting.isEmpty()) {
            return Optional.of(0);
        }

        Map<RecognitionExclusionEntry, RecognitionExclusionMatcher> exclusions = new LinkedHashMap<>();
        Map<String, DeviceRecognition.AssetNetwork> networks = new HashMap<>();
        Map<String, List<UUID>> taps = new HashMap<>();
        boolean segmentScope = needsNetworks;
        nzyme.getDatabase().useHandle(handle -> {
            exclusions.putAll(recognition.exclusions().compileAlertExclusions(handle, organizationId, tenantId));
            boolean loadNetworks = segmentScope
                    || exclusions.values().stream().anyMatch(RecognitionExclusionMatcher::needsAddresses);

            Set<String> macs = new TreeSet<>();
            for (Sighting sighting : alerting) {
                macs.add(sighting.mac());
            }

            if (loadNetworks) {
                networks.putAll(recognition.networksOf(handle, organizationId, tenantId, macs));
            }

            DateTime since = DateTime.now().minusMinutes(TAP_LOOKBACK_MINUTES);
            for (String mac : macs) {
                taps.put(mac, nzyme.getAssetsManager().findTapsOfMac(handle, mac, organizationId, tenantId, since));
            }
        });

        int raised = 0;
        Map<Long, Long> exclusionMatches = new HashMap<>();
        for (Sighting sighting : alerting) {
            RecognitionSettings.Alerting setting = settings.alerting(sighting.definitionId(), sighting.categoryId());
            DeviceRecognition.AssetNetwork network = networks.getOrDefault(sighting.mac(), DeviceRecognition.AssetNetwork.NONE);

            if (setting.scope() == RecognitionSettings.AlertScope.SEGMENTS
                    && Collections.disjoint(setting.segments(), network.segments())) {
                continue;
            }

            Optional<RecognitionExclusionEntry> excludedBy = RecognitionExclusions.covering(exclusions,
                    sighting.definitionId(), sighting.categoryId(), sighting.ancestorIds(), sighting.mac(), network);
            if (excludedBy.isPresent()) {
                exclusionMatches.merge(excludedBy.get().id(), 1L, Long::sum);
                continue;
            }

            try {
                raise(organizationId, tenantId, sighting, taps.getOrDefault(sighting.mac(), List.of()));
                raised++;
            } catch (Exception e) {
                LOG.error("Could not raise vampire alert for asset [{}] of tenant [{}/{}].",
                        sighting.mac(), organizationId, tenantId, e);
            }
        }

        if (!exclusionMatches.isEmpty()) {
            nzyme.getDatabase().useHandle(handle -> recognition.exclusions().recordMatches(handle, exclusionMatches));
        }

        return Optional.of(raised);
    }

    private void raise(UUID organizationId, UUID tenantId, Sighting sighting, List<UUID> taps) {
        Map<String, String> attributes = new HashMap<>();
        attributes.put("asset_uuid", sighting.assetUuid().toString());
        attributes.put("mac", sighting.mac());
        attributes.put("definition_id", sighting.definitionId());
        attributes.put("definition_name", sighting.definitionName());
        attributes.put("category_id", sighting.categoryId());
        attributes.put("category_name", sighting.categoryName());
        attributes.put("score", String.valueOf(sighting.score()));
        if (sighting.vendor() != null) {
            attributes.put("vendor", sighting.vendor());
        }

        nzyme.getDetectionAlertService().raiseAlert(
                organizationId,
                tenantId,
                null,
                taps.isEmpty() ? AlertOrigin.noLocation() : AlertOrigin.taps(taps),
                DetectionType.ASSETS_VAMPIRE,
                Subsystem.ETHERNET,
                "Asset with MAC address \"" + sighting.mac() + "\" was recognized as vampire \""
                        + sighting.definitionName() + "\" (" + sighting.categoryName() + ").",
                attributes,
                Set.of("asset_uuid", "definition_id")
        );
    }

}
