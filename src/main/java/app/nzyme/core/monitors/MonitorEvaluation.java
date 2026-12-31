package app.nzyme.core.monitors;

import app.nzyme.core.NzymeNode;
import app.nzyme.core.assets.AssetFilters;
import app.nzyme.core.bluetooth.BluetoothDeviceFilters;
import app.nzyme.core.dot11.db.filters.Dot11BSSIDFilters;
import app.nzyme.core.dot11.db.filters.Dot11ChannelSwitchFilters;
import app.nzyme.core.dot11.db.filters.Dot11ConnectedClientFilters;
import app.nzyme.core.dot11.db.filters.Dot11DisconnectedClientFilters;
import app.nzyme.core.dot11.db.filters.Dot11DiscoFilters;
import app.nzyme.core.ethernet.arp.ARPFilters;
import app.nzyme.core.ethernet.dhcp.DHCPFilters;
import app.nzyme.core.ethernet.dns.filters.DnsFilters;
import app.nzyme.core.ethernet.ipv6transition.Ipv6TransitionFilters;
import app.nzyme.core.ethernet.l4.filters.L4Filters;
import app.nzyme.core.ethernet.nat.NATTraversalDiscoveryFilters;
import app.nzyme.core.ethernet.nat.STUNNegotiationFilters;
import app.nzyme.core.ethernet.ndp.NdpFilters;
import app.nzyme.core.ethernet.portalintegrity.PortalIntegrityReportFilters;
import app.nzyme.core.ethernet.rtsp.RTSPFilters;
import app.nzyme.core.ethernet.socks.SOCKSFilters;
import app.nzyme.core.ethernet.rdp.RDPFilters;
import app.nzyme.core.ethernet.remote.RemoteAccessFilters;
import app.nzyme.core.ethernet.remote.RemoteAccessProtocol;
import app.nzyme.core.ethernet.ssh.SSHFilters;
import app.nzyme.core.ethernet.snmp.SNMPFilters;
import app.nzyme.core.ethernet.vnc.VNCFilters;
import app.nzyme.core.ethernet.time.ntp.NTPFilters;
import app.nzyme.core.ethernet.tls.TLSCertificateFilters;
import app.nzyme.core.ethernet.tls.TLSSessionFilters;
import app.nzyme.core.ethernet.vpn.VPNFilters;
import app.nzyme.core.ethernet.webrtc.WebRTCFilters;
import app.nzyme.core.detection.alerts.AlertOrigin;
import app.nzyme.core.monitors.db.MonitorEntry;
import app.nzyme.core.taps.Tap;
import app.nzyme.core.util.TimeRange;
import app.nzyme.core.util.filters.FilterParser;
import app.nzyme.core.util.filters.FilterScope;
import app.nzyme.core.util.filters.Filters;
import app.nzyme.core.util.filters.SqlFilterProvider;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.collect.Maps;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.joda.time.DateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class MonitorEvaluation {

    private static final Logger LOG = LogManager.getLogger(MonitorEvaluation.class);

    private static final Cache<UUID, Boolean> WARNED = CacheBuilder.newBuilder()
            .expireAfterWrite(10, TimeUnit.MINUTES)
            .maximumSize(10_000)
            .build();

    private final NzymeNode nzyme;

    public MonitorEvaluation(NzymeNode nzyme) {
        this.nzyme = nzyme;
    }

    // The filters of a monitor are those of the list its type counts.
    public static SqlFilterProvider filterProvider(MonitorType type) {
        return switch (type) {
            case DOT11_BSSID -> new Dot11BSSIDFilters();
            case DOT11_CLIENT_CONNECTED -> new Dot11ConnectedClientFilters();
            case DOT11_CLIENT_DISCONNECTED -> new Dot11DisconnectedClientFilters();
            case DOT11_DISCO_FRAME -> new Dot11DiscoFilters();
            case DOT11_CHANNEL_SWITCH -> new Dot11ChannelSwitchFilters();
            case BLUETOOTH_DEVICE -> new BluetoothDeviceFilters();
            case ETHERNET_ASSET -> new AssetFilters();
            case ETHERNET_L4_SESSION -> new L4Filters();
            case ETHERNET_DNS_TRANSACTION -> new DnsFilters();
            case ETHERNET_DHCP_TRANSACTION -> new DHCPFilters();
            case ETHERNET_ARP_PACKET -> new ARPFilters();
            case ETHERNET_NDP_MESSAGE -> new NdpFilters();
            case ETHERNET_SSH_SESSION -> new SSHFilters();
            case ETHERNET_VNC_SESSION -> new VNCFilters();
            case ETHERNET_SNMP_PAIR -> new SNMPFilters();
            case ETHERNET_RDP_SESSION -> new RDPFilters();
            case ETHERNET_TELNET_SESSION, ETHERNET_RLOGIN_SESSION, ETHERNET_WINRM_SESSION,
                 ETHERNET_IPMI_SESSION -> new RemoteAccessFilters(RemoteAccessProtocol.ofMonitorType(type).orElseThrow());
            case ETHERNET_SOCKS_TUNNEL -> new SOCKSFilters();
            case ETHERNET_VPN_TUNNEL -> new VPNFilters();
            case ETHERNET_IPV6_TRANSITION_TUNNEL -> new Ipv6TransitionFilters();
            case ETHERNET_TLS_SESSION -> new TLSSessionFilters();
            case ETHERNET_TLS_CERTIFICATE -> new TLSCertificateFilters();
            case ETHERNET_RTSP_STREAM -> new RTSPFilters();
            case ETHERNET_WEBRTC_SESSION -> new WebRTCFilters();
            case ETHERNET_NTP_TRANSACTION -> new NTPFilters();
            case ETHERNET_STUN_DISCOVERY -> new NATTraversalDiscoveryFilters();
            case ETHERNET_STUN_CONNECTION -> new STUNNegotiationFilters();
            case ETHERNET_PORTAL_INTEGRITY_REPORT -> new PortalIntegrityReportFilters();
        };
    }

    public void evaluate(MonitorEntry monitor, MonitorType type, TimeRange lookback, DateTime at) {
        Filters filters = FilterParser.parseFiltersQueryParameter(
                monitor.filters(), FilterScope.tenant(monitor.organizationId(), monitor.tenantId()));

        // Without definitions, a monitor of BSSIDs that are not a certain device would count all of them.
        if (type == MonitorType.DOT11_BSSID && nzyme.getDot11().bandits().catalog().isEmpty()
                && Dot11BSSIDFilters.DEVICE_FIELDS.stream().anyMatch(filters::uses)) {
            if (WARNED.asMap().putIfAbsent(monitor.uuid(), true) == null) {
                LOG.warn("Monitor [{}] filters BSSIDs by recognized devices, but this node has no WiFi device "
                        + "definitions loaded. It is not evaluated. Reported once in ten minutes for a monitor.",
                        monitor.uuid());
            }

            return;
        }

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
            case ETHERNET_VNC_SESSION -> nzyme.getEthernet().vnc().sessions()
                    .count(lookback, filters, taps);
            case ETHERNET_SNMP_PAIR -> nzyme.getEthernet().snmp()
                    .count(lookback, filters, taps);
            case ETHERNET_RDP_SESSION -> nzyme.getEthernet().rdp().sessions()
                    .count(lookback, filters, taps);
            case ETHERNET_TELNET_SESSION, ETHERNET_RLOGIN_SESSION, ETHERNET_WINRM_SESSION,
                 ETHERNET_IPMI_SESSION -> nzyme.getEthernet().remoteAccess()
                    .sessions(RemoteAccessProtocol.ofMonitorType(type).orElseThrow())
                    .count(lookback, filters, taps);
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
