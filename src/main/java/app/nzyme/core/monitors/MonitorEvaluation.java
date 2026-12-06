package app.nzyme.core.monitors;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.detection.alerts.AlertOrigin;
import app.nzyme.core.monitors.db.MonitorEntry;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.FilterParser;
import app.nzyme.core.util.filters.FilterScope;
import app.nzyme.core.util.filters.Filters;
import com.google.common.collect.Maps;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class MonitorEvaluation {

    private static final Logger LOG = LogManager.getLogger(MonitorEvaluation.class);

    private final NzymeNode nzyme;

    public MonitorEvaluation(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    public void evaluate(MonitorEntry monitor, MonitorType type, TimeRange lookback, DateTime at) {
        Filters filters = FilterParser.parseFiltersQueryParameter(
                monitor.filters(), FilterScope.tenant(monitor.organizationId(), monitor.tenantId()));
        List<UUID> taps;
        if (monitor.taps() != null) {
            taps = monitor.taps();
        } else {
            taps = nzyme.getTapManager().findAllTapsOfTenant(monitor.organizationId(), monitor.tenantId())
                    .stream()
                    .map(Tap::uuid)
                    .toList();
        }

        long count = switch (type) {
            case DOT11_BSSID -> nzyme.getDot11()
                    .countBSSIDs(lookback, filters, taps);
            case DOT11_CLIENT_CONNECTED -> nzyme.getDot11()
                    .countBSSIDClients(lookback, filters, taps);
            case DOT11_CLIENT_DISCONNECTED -> nzyme.getDot11()
                    .countClients(lookback, filters, false, taps);
            case DOT11_DISCO_FRAME -> nzyme.getDot11()
                    .countDiscoFrames(lookback, filters, null, taps);
            case DOT11_CHANNEL_SWITCH -> nzyme.getDot11()
                    .countChannelSwitches(lookback, filters, null, taps);
            case BLUETOOTH_DEVICE -> nzyme.getBluetooth()
                    .countAllDevices(lookback, filters, taps);
            case ETHERNET_ASSET -> nzyme.getAssetsManager()
                    .countAssets(lookback, filters, monitor.organizationId(), monitor.tenantId());
            case ETHERNET_L4_SESSION -> nzyme.getEthernet().l4()
                    .countAllSessions(lookback, filters, taps);
            case ETHERNET_DNS_TRANSACTION -> nzyme.getEthernet().dns()
                    .countAllQueries(lookback, filters, taps);
            case ETHERNET_DHCP_TRANSACTION -> nzyme.getEthernet().dhcp()
                    .countAllTransactions(lookback, filters, taps);
            case ETHERNET_ARP_PACKET -> nzyme.getEthernet().arp()
                    .countAllPackets(lookback, filters, taps);
            case ETHERNET_NDP_MESSAGE -> nzyme.getEthernet().ndp()
                    .countAllMessages(lookback, filters, taps);
            case ETHERNET_SSH_SESSION -> nzyme.getEthernet().ssh()
                    .countAllSessions(lookback, filters, taps);
            case ETHERNET_SOCKS_TUNNEL -> nzyme.getEthernet().socks()
                    .countAllTunnels(lookback, filters, taps);
            case ETHERNET_VPN_TUNNEL -> nzyme.getEthernet().vpn()
                    .countAllTunnels(lookback, filters, taps);
            case ETHERNET_IPV6_TRANSITION_TUNNEL -> nzyme.getEthernet().ipv6Transition()
                    .countAllTunnels(lookback, filters, taps);
            case ETHERNET_TLS_SESSION -> nzyme.getEthernet().tls()
                    .countAllSessions(lookback, filters, taps);
            case ETHERNET_TLS_CERTIFICATE -> nzyme.getEthernet().tls()
                    .countAllCertificates(lookback, filters, taps);
            case ETHERNET_RTSP_STREAM -> nzyme.getEthernet().rtsp()
                    .countAllStreams(lookback, filters, taps);
            case ETHERNET_WEBRTC_SESSION -> nzyme.getEthernet().webRtc()
                    .countAllSessions(lookback, filters, taps);
            case ETHERNET_NTP_TRANSACTION -> nzyme.getEthernet().ntp()
                    .countAllTransactions(lookback, filters, taps);
            case ETHERNET_STUN_DISCOVERY -> nzyme.getEthernet().nat()
                    .countAllDiscoveries(lookback, filters, taps);
            case ETHERNET_STUN_CONNECTION -> nzyme.getEthernet().nat()
                    .countAllNegotiations(lookback, filters, taps);
            case ETHERNET_PORTAL_INTEGRITY_REPORT -> nzyme.getEthernet().portalIntegrity()
                    .countAllIntegrityReports(lookback, filters, taps);
        };

        if (count > monitor.triggerCondition()) {
            Map<String, String> attributes = Maps.newHashMap();
            attributes.put("monitor_uuid", monitor.uuid().toString());
            attributes.put("monitor_name", monitor.name());
            attributes.put("monitor_type", monitor.type());
            attributes.put("trigger_condition", String.valueOf(monitor.triggerCondition()));
            attributes.put("result_count", String.valueOf(count));

            nzyme.getDetectionAlertService().raiseAlert(
                    monitor.organizationId(),
                    monitor.tenantId(),
                    null,
                    AlertOrigin.location(monitor.locationId()),
                    type.getDetectionType(),
                    type.getSubsystem(),
                    "Monitor \"" + monitor.name() + "\" triggered.",
                    attributes,
                    Set.of("monitor_uuid")
            );

            nzyme.getMonitors().setLastEventOfMonitor(monitor.uuid(), at);
        } else {
            LOG.debug("Monitor [{}] result count <{}> is below trigger condition <{}>. No alert.",
                    monitor.uuid(), count, monitor.triggerCondition());
        }
    }

}
