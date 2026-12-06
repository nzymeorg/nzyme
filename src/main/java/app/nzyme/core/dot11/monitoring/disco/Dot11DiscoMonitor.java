package app.nzyme.core.dot11.monitoring.disco;

import app.nzyme.core.taps.intake.DetectionReplay;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.TimeRangeFactory;
import com.google.common.collect.Lists;
import jakarta.annotation.Nullable;
import org.joda.time.Duration;
import java.util.UUID;
import app.nzyme.core.NzymeNode;
import app.nzyme.core.detection.alerts.AlertOrigin;
import app.nzyme.core.detection.alerts.DetectionType;
import app.nzyme.core.dot11.db.monitoring.MonitoredSSID;
import app.nzyme.core.dot11.monitoring.disco.monitormethods.DiscoMonitorFactory;
import app.nzyme.core.dot11.monitoring.disco.monitormethods.DiscoMonitorMethodType;
import app.nzyme.core.periodicals.Periodical;
import app.nzyme.core.security.authentication.db.OrganizationEntry;
import app.nzyme.core.security.authentication.db.TenantEntry;
import app.nzyme.core.taps.Tap;
import app.nzyme.plugin.Subsystem;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.datatype.joda.JodaModule;
import com.google.common.collect.Maps;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.List;
import java.util.Map;
import java.util.Set;

public class Dot11DiscoMonitor extends Periodical {

    private static final String REPLAY_NAME = "dot11_disco_monitor";
    private static final Duration REPLAY_STEP = Duration.standardHours(12);

    private static final Logger LOG = LogManager.getLogger(Dot11DiscoMonitor.class);

    private final NzymeNode nzyme;
    private final ObjectMapper om;

    public Dot11DiscoMonitor(NzymeNode nzyme) {
        this.nzyme = nzyme;
        this.om = JsonMapper.builder()
                .addModule(new JodaModule())
                .build();
    }

    @Override
    protected void execute() {
        List<TenantEntry> tenants = Lists.newArrayList();

        for (OrganizationEntry org : nzyme.getAuthenticationService().findAllOrganizations()) {
            for (TenantEntry tenant : nzyme.getAuthenticationService().findAllTenantsOfOrganization(org.uuid())) {
                tenants.add(tenant);
                check(org.uuid(), tenant.uuid(), null, TimeRangeFactory.oneDay());
            }
        }

        /*
         * Every run looks at the last day, which includes what a tap delivered late of that day. This goes over
         * what was recorded before that, for the taps that delivered it.
         */
        DetectionReplay replay = nzyme.getTablesService().backfills().replay();
        DetectionReplay.Budget budget = DetectionReplay.Budget.of(this);
        for (TenantEntry tenant : DetectionReplay.inTurn(tenants)) {
            try {
                Set<UUID> lateTaps = replay.tapsInReplay(REPLAY_NAME, tenant.organizationUuid(), tenant.uuid());

                replay.replayWindows(REPLAY_NAME, tenant.organizationUuid(), tenant.uuid(), () -> REPLAY_STEP, budget,
                        moment -> {
                            check(tenant.organizationUuid(), tenant.uuid(), lateTaps,
                                    TimeRange.create(moment.minusDays(1), moment, false));
                            return true;
                        });
            } catch (Exception e) {
                LOG.error("Could not run disconnection monitor over late data of tenant [{}/{}]. Skipping.",
                        tenant.organizationUuid(), tenant.uuid(), e);
            }
        }
    }

    private void check(UUID organizationId, UUID tenantId, @Nullable Set<UUID> taps, TimeRange timeRange) {
        for (MonitoredSSID monitoredNetwork : nzyme.getDot11().findAllMonitoredSSIDs(organizationId, tenantId)) {
            check(organizationId, tenantId, monitoredNetwork, taps, timeRange);
        }
    }

    private void check(UUID organizationId,
                       UUID tenantId,
                       MonitoredSSID monitoredNetwork,
                       @Nullable Set<UUID> taps,
                       TimeRange timeRange) {
        if (!monitoredNetwork.enabledDiscoMonitor() || monitoredNetwork.discoMonitorType() == null) {
            return;
        }

        DiscoMonitorMethodType method;
        try {
            method = DiscoMonitorMethodType.valueOf(monitoredNetwork.discoMonitorType());
        } catch(IllegalArgumentException e) {
            LOG.error("Unknown 802.11 disconnection monitor method [{}] for monitored network " +
                            "[{}]. Skipping.", monitoredNetwork.discoMonitorType(), monitoredNetwork.uuid());
            return;
        }

        List<Tap> tenantTaps = nzyme.getTapManager()
                .findAllTapsOfTenant(monitoredNetwork.organizationId(), monitoredNetwork.tenantId());

        List<Tap> checkedTaps = taps == null
                ? tenantTaps : tenantTaps.stream().filter(tap -> taps.contains(tap.uuid())).toList();

        Map<Tap, List<DiscoMonitorAnomaly>> anomalies = DiscoMonitorFactory
                .build(nzyme, method, monitoredNetwork)
                .execute(checkedTaps, timeRange);

        // Trigger alerts.
        for (Map.Entry<Tap, List<DiscoMonitorAnomaly>> anomaly : anomalies.entrySet()) {
            Tap tap = anomaly.getKey();

            String anomaliesAttribute;
            try {
                anomaliesAttribute = this.om.writeValueAsString(anomaly.getValue());
            } catch(Exception e) {
                throw new RuntimeException("Could not build anomalies alert parameter.", e);
            }

            Map<String, String> attributes = Maps.newHashMap();
            attributes.put("anomalies", anomaliesAttribute);
            attributes.put("tap_id", tap.uuid().toString());
            attributes.put("tap_name", tap.name());

            nzyme.getDetectionAlertService().raiseAlert(
                    organizationId,
                    tenantId,
                    monitoredNetwork.uuid(),
                    AlertOrigin.tap(tap.uuid()),
                    DetectionType.DOT11_MONITOR_DISCO_ANOMALIES,
                    Subsystem.DOT11,
                    "Detected disconnection activity anomalies for monitored " +
                            "network \"" + monitoredNetwork.ssid() + "\" (Tap: \"" + tap.name() + "\")",
                    attributes,
                    Set.of("tap_id")
            );
        }
    }

    @Override
    public String getName() {
        return "802.11 Disco Monitor";
    }

}
