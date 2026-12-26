/*
 * This file is part of Nzyme.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the Server Side Public License, version 1,
 * as published by MongoDB, Inc.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * Server Side Public License for more details.
 *
 * You should have received a copy of the Server Side Public License
 * along with this program. If not, see
 * <http://www.mongodb.com/licensing/server-side-public-license>.
 */

package app.nzyme.core.util;

import app.nzyme.core.ethernet.InternalAddressRewrites;
import app.nzyme.core.ethernet.portalintegrity.PortalIntegrityMonitor;
import app.nzyme.core.dashboards.DashboardContent;
import app.nzyme.core.dashboards.DashboardTopology;
import app.nzyme.core.database.maintenance.DatabaseMaintenance;
import app.nzyme.core.ethernet.beacons.BeaconDetector;
import app.nzyme.core.dot11.monitoring.Dot11MultipleChannelsMonitor;
import app.nzyme.core.dot11.advertisements.AdvertisementAnomalyDetector;
import app.nzyme.core.dot11.disco.DiscoAnomalyDetector;
import app.nzyme.core.dot11.monitoring.channelswitches.Dot11ChannelSwitchMonitor;
import app.nzyme.core.dot11.monitoring.ssids.HiddenAccessPointMonitor;
import app.nzyme.core.dot11.monitoring.ssids.KnownNetworkMonitor;
import app.nzyme.core.ethernet.recon.ReconDetector;
import app.nzyme.core.ethernet.spoofing.ArpSpoofingDetector;
import app.nzyme.core.ethernet.spoofing.DhcpSpoofingDetector;
import app.nzyme.core.ethernet.spoofing.DnsSpoofingDetector;
import app.nzyme.core.ethernet.dns.tunnels.DnsTunnelDetector;
import app.nzyme.core.ethernet.segmentation.SegmentationEngine;
import app.nzyme.core.assets.ActiveAssetHistory;
import app.nzyme.core.assets.identity.DuplicateMacDetector;
import app.nzyme.core.assets.identity.IdentityChangeDetector;
import app.nzyme.core.assets.identity.AssetSuccessorDetector;
import app.nzyme.core.assets.recognition.RecognitionEvaluator;
import app.nzyme.core.assets.recognition.VampireAlerts;
import app.nzyme.core.assets.routers.RouterDetector;
import app.nzyme.core.ethernet.spoofing.NameResolutionSpoofingDetector;
import app.nzyme.core.bluetooth.sig.BluetoothSigService;
import app.nzyme.core.context.ContextService;
import app.nzyme.core.crypto.Crypto;
import app.nzyme.core.database.DatabaseImpl;
import app.nzyme.core.database.PoolMetricsTracker;
import app.nzyme.core.security.NodeFilePermissions;
import app.nzyme.core.connect.ConnectDataset;
import app.nzyme.core.integrations.geoip.GeoIpService;
import app.nzyme.core.monitors.MonitorExecutionTaskHandler;
import app.nzyme.core.ouis.OuiService;
import app.nzyme.core.taps.intake.ReportIntake;
import app.nzyme.core.rest.interceptors.TapTableSizeInterceptor;
import app.nzyme.core.search.SearchService;
import app.nzyme.core.dot11.trilateration.LocationSolver;
import app.nzyme.core.security.authentication.PasswordHasher;
import app.nzyme.core.tables.bluetooth.BluetoothTable;
import app.nzyme.core.tables.ethernet.*;
import app.nzyme.core.tables.dot11.Dot11Table;
import app.nzyme.core.tables.uav.UAVTable;
import app.nzyme.core.timelines.tasks.Dot11BSSIDTimelineCalculationTaskHandler;
import app.nzyme.core.timelines.tasks.Dot11SSIDTimelineCalculationTaskHandler;
import app.nzyme.core.uav.Uav;

import static com.codahale.metrics.MetricRegistry.name;

public class MetricNames {

    public static final String OUI_LOOKUP_TIMING = name(OuiService.class, "lookup-timing");
    public static final String BTSIG_CID_LOOKUP_TIMING = name(BluetoothSigService.class, "company-id-lookup-timing");
    public static final String BTSIG_SUUID_LOOKUP_TIMING = name(BluetoothSigService.class, "service-uuid-lookup-timing");
    public static final String DATABASE_SIZE = name(DatabaseImpl.class, "size");
    public static final String FILE_PERMISSION_ISSUES = name(NodeFilePermissions.class, "issues");
    public static final String DATABASE_POOL_IDLE_CONNECTIONS = PoolMetricsTracker.metricName(DatabaseImpl.POOL_NAME, PoolMetricsTracker.IDLE_CONNECTIONS);
    public static final String DATABASE_POOL_TOTAL_CONNECTIONS = PoolMetricsTracker.metricName(DatabaseImpl.POOL_NAME, PoolMetricsTracker.TOTAL_CONNECTIONS);
    public static final String DATABASE_POOL_MAX_CONNECTIONS = PoolMetricsTracker.metricName(DatabaseImpl.POOL_NAME, PoolMetricsTracker.MAX_CONNECTIONS);
    public static final String DATABASE_POOL_PEAK_ACTIVE_CONNECTIONS = PoolMetricsTracker.metricName(DatabaseImpl.POOL_NAME, PoolMetricsTracker.PEAK_ACTIVE_CONNECTIONS);
    public static final String DATABASE_POOL_PEAK_PENDING_CONNECTIONS = PoolMetricsTracker.metricName(DatabaseImpl.POOL_NAME, PoolMetricsTracker.PEAK_PENDING_CONNECTIONS);
    public static final String DATABASE_POOL_CONNECTION_TIMEOUT_RATE = PoolMetricsTracker.metricName(DatabaseImpl.POOL_NAME, PoolMetricsTracker.CONNECTION_TIMEOUT_RATE);
    public static final String DATABASE_POOL_WAIT_TIMER = PoolMetricsTracker.metricName(DatabaseImpl.POOL_NAME, PoolMetricsTracker.WAIT);
    public static final String DATABASE_POOL_USAGE_HISTOGRAM = PoolMetricsTracker.metricName(DatabaseImpl.POOL_NAME, PoolMetricsTracker.USAGE);
    public static final String CONNECT_DATA_REFRESH_TIMER = name(ConnectDataset.class, "refresh-timing");
    public static final String CONNECT_DATA_FAILING = name(ConnectDataset.class, "failing");
    public static final String GEOIP_CACHE_SIZE = name(GeoIpService.class, "cache-size");
    public static final String GEOIP_LOOKUP_TIMING_UNCACHED = name(GeoIpService.class, "lookup-timing-uncached");
    public static final String PGP_ENCRYPTION_TIMING = name(Crypto.class, "encryption-timing");
    public static final String PGP_DECRYPTION_TIMING = name(Crypto.class, "decryption-timing");
    public static final String PASSWORD_HASHING_TIMER = name(PasswordHasher.class, "hashing-timer");
    public static final String TAP_TABLE_REQUEST_SIZES = name(TapTableSizeInterceptor.class, "request_size");
    public static final String TAP_REPORTS_LATE = name(ReportIntake.class, "late");
    public static final String TAP_REPORTS_REPEATED = name(ReportIntake.class, "repeated");
    public static final String TAP_REPORTS_DEFERRED = name(ReportIntake.class, "deferred");
    public static final String CONTEXT_MAC_CACHE_SIZE = name(ContextService.class, "mac-cache-size");
    public static final String CONTEXT_MAC_LOOKUP_TIMING = name(ContextService.class, "mac-lookup-timing");
    public static final String CONTEXT_NETWORK_CACHE_SIZE = name(ContextService.class, "network-cache-size");
    public static final String CONTEXT_NETWORK_LOOKUP_TIMING = name(ContextService.class, "network-lookup-timing");

    public static final String DOT11_TOTAL_REPORT_PROCESSING_TIMER = name(Dot11Table.class, "total-report-processing-timing");
    public static final String DOT11_BSSID_REPORT_PROCESSING_TIMER = name(Dot11Table.class, "bssid-report-processing-timing");
    public static final String DOT11_CLIENTS_REPORT_PROCESSING_TIMER = name(Dot11Table.class, "clients-report-processing-timing");
    public static final String DOT11_DISCO_REPORT_PROCESSING_TIMER = name(Dot11Table.class, "disco-report-processing-timing");
    public static final String DOT11_CONNECTION_FRAMES_REPORT_PROCESSING_TIMER = name(Dot11Table.class, "connection-frames-report-processing-timing");
    public static final String DOT11_DISCO_ANOMALY_DETECTION_RUN_TIMER = name(DiscoAnomalyDetector.class, "detection-run-timing");
    public static final String DOT11_ADVERTISEMENT_ANOMALY_DETECTION_RUN_TIMER = name(AdvertisementAnomalyDetector.class, "detection-run-timing");
    public static final String DOT11_CHANNEL_SWITCH_REPORT_PROCESSING_TIMER = name(Dot11Table.class, "channel-switch-report-processing-timing");
    public static final String DOT11_CHANNEL_SWITCH_MONITOR_RUN_TIMER = name(Dot11ChannelSwitchMonitor.class, "run-timing");
    public static final String DOT11_MULTIPLE_CHANNELS_MONITOR_RUN_TIMER = name(Dot11MultipleChannelsMonitor.class, "run-timing");
    public static final String DOT11_HIDDEN_ACCESS_POINT_MONITOR_RUN_TIMER = name(HiddenAccessPointMonitor.class, "run-timing");
    public static final String DOT11_KNOWN_NETWORK_SIGNAL_STRENGTH_TIMER = name(KnownNetworkMonitor.class, "signal-strength-timing");
    public static final String DOT11_ALERT_PROCESSING_TIMER = name(Dot11Table.class, "alert-processing-timing");
    public static final String DOT11_BANDIT_MATCHING_TIMER = name(Dot11Table.class, "bandit-matching-timing");

    public static final String BLUETOOTH_TOTAL_REPORT_PROCESSING_TIMER = name(BluetoothTable.class, "total-report-processing-timing");

    public static final String ARP_TOTAL_REPORT_PROCESSING_TIMER = name(ARPTable.class, "total-report-processing-timing");
    public static final String ARP_ASSET_REGISTRATION_PROCESSING_TIMER = name(ARPTable.class, "asset-registration-processing-timing");
    public static final String NAMERES_TOTAL_REPORT_PROCESSING_TIMER = name(NameResolutionTable.class, "total-report-processing-timing");
    public static final String MDNS_TOTAL_REPORT_PROCESSING_TIMER = name(MdnsServicesTable.class, "total-report-processing-timing");
    public static final String ICMP_TOTAL_REPORT_PROCESSING_TIMER = name(ICMPTable.class, "total-report-processing-timing");
    public static final String NDP_TOTAL_REPORT_PROCESSING_TIMER = name(NDPTable.class, "total-report-processing-timing");

    public static final String DNS_TOTAL_REPORT_PROCESSING_TIMER = name(DNSTable.class, "total-report-processing-timing");
    public static final String DNS_STATISTICS_REPORT_PROCESSING_TIMER = name(DNSTable.class, "statistics-report-processing-timing");
    public static final String DNS_PAIRS_REPORT_PROCESSING_TIMER = name(DNSTable.class, "pairs-report-processing-timing");
    public static final String DNS_LOG_REPORT_PROCESSING_TIMER = name(DNSTable.class, "log-report-processing-timing");

    public static final String TCP_TOTAL_REPORT_PROCESSING_TIMER = name(TCPTable.class, "total-report-processing-timing");
    public static final String TCP_SESSIONS_REPORT_PROCESSING_TIMER = name(TCPTable.class, "sessions-report-processing-timing");
    public static final String TCP_PROBES_REPORT_PROCESSING_TIMER = name(TCPTable.class, "probes-report-processing-timing");
    public static final String TCP_SESSION_DISCOVERY_QUERY_TIMER = name(TCPTable.class, "session-discovery-query-timing");
    public static final String TCP_ASSET_REGISTRATION_PROCESSING_TIMER = name(TCPTable.class, "asset-registration-processing-timing");

    public static final String UDP_TOTAL_REPORT_PROCESSING_TIMER = name(UDPTable.class, "total-report-processing-timing");
    public static final String UDP_CONVERSATIONS_REPORT_PROCESSING_TIMER = name(UDPTable.class, "conversations-report-processing-timing");
    public static final String UDP_CONVERSATION_DISCOVERY_QUERY_TIMER = name(UDPTable.class, "conversation-discovery-query-timing");
    public static final String UDP_ASSET_REGISTRATION_PROCESSING_TIMER = name(UDPTable.class, "asset-registration-processing-timing");

    public static final String SOCKS_TOTAL_REPORT_PROCESSING_TIMER = name(SOCKSTable.class, "total-report-processing-timing");
    public static final String VPN_TOTAL_REPORT_PROCESSING_TIMER = name(VPNTable.class, "total-report-processing-timing");
    public static final String IPV6_TRANSITION_TOTAL_REPORT_PROCESSING_TIMER = name(Ipv6TransitionTable.class, "total-report-processing-timing");
    public static final String SSH_TOTAL_REPORT_PROCESSING_TIMER = name(SSHTable.class, "total-report-processing-timing");
    public static final String VNC_TOTAL_REPORT_PROCESSING_TIMER = name(VNCTable.class, "total-report-processing-timing");
    public static final String SNMP_TOTAL_REPORT_PROCESSING_TIMER = name(SNMPTable.class, "total-report-processing-timing");
    public static final String RDP_TOTAL_REPORT_PROCESSING_TIMER = name(RDPTable.class, "total-report-processing-timing");
    public static final String REMOTE_ACCESS_TOTAL_REPORT_PROCESSING_TIMER = name(RemoteAccessTable.class, "total-report-processing-timing");
    public static final String TLS_TOTAL_REPORT_PROCESSING_TIMER = name(TLSTable.class, "total-report-processing-timing");
    public static final String DHCP_TOTAL_REPORT_PROCESSING_TIMER = name(DHCPTable.class, "total-report-processing-timing");
    public static final String DHCP_TRANSACTIONS_FOUR_REPORT_PROCESSING_TIMER = name(DHCPTable.class, "txs-four-report-processing-timing");
    public static final String DHCP_TRANSACTIONS_SIX_REPORT_PROCESSING_TIMER = name(DHCPTable.class, "txs-six-report-processing-timing");
    public static final String DHCP_ASSET_REGISTRATION_PROCESSING_TIMER = name(DHCPTable.class, "asset-registration-processing-timing");
    public static final String NTP_TOTAL_REPORT_PROCESSING_TIMER = name(NTPTable.class, "total-report-processing-timing");
    public static final String RTSP_TOTAL_REPORT_PROCESSING_TIMER = name(RTSPTable.class, "total-report-processing-timing");
    public static final String NAT_TOTAL_REPORT_PROCESSING_TIMER = name(NATTable.class, "total-report-processing-timing");
    public static final String NAT_DISCOVERIES_REPORT_PROCESSING_TIMER = name(NATTable.class, "discoveries-report-processing-timing");
    public static final String NAT_NEGOTIATIONS_REPORT_PROCESSING_TIMER = name(NATTable.class, "negotiations-report-processing-timing");
    public static final String WEBRTC_TOTAL_REPORT_PROCESSING_TIMER = name(WebRTCTable.class, "total-report-processing-timing");
    public static final String WEBRTC_CONVERSATIONS_REPORT_PROCESSING_TIMER = name(WebRTCTable.class, "conversations-report-processing-timing");

    public static final String PORTAL_INTEGRITY_URL_REPORT_PROCESSING_TIMER = name(PortalIntegrityTable.class, "url-report-processing-timing");
    public static final String PORTAL_INTEGRITY_MONITOR_RUN_TIMER = name(PortalIntegrityMonitor.class, "run-timing");

    public static final String UAV_TOTAL_REPORT_PROCESSING_TIMER = name(UAVTable.class, "total-report-processing-timing");

    public static final String DASHBOARD_CONTENT_BUILD_TIMER = name(DashboardContent.class, "build-timing");
    public static final String SEARCH_INSTANT_TIMER = name(SearchService.class, "instant-timing");
    public static final String SEARCH_RECORDED_TIMER = name(SearchService.class, "recorded-timing");
    public static final String TRILATERATION_SOLVE_TIMER = name(LocationSolver.class, "solve-timing");
    public static final String DASHBOARD_TOPOLOGY_BUILD_TIMER = name(DashboardTopology.class, "build-timing");
    public static final String ACTIVE_ASSET_HISTORY_REBUILD_TIMER = name(ActiveAssetHistory.class, "rebuild-timing");

    public static final String DATABASE_STATISTICS_COLLECTION_TIMER = name(DatabaseMaintenance.class, "statistics-collection-timing");
    public static final String DATABASE_USAGE_CALCULATION_TIMER = name(DatabaseMaintenance.class, "usage-calculation-timing");

    public static final String BEACON_DETECTION_RUN_TIMER = name(BeaconDetector.class, "detection-run-timing");
    public static final String BEACON_CANDIDATE_DISCOVERY_TIMER = name(BeaconDetector.class, "candidate-discovery-timing");

    public static final String RECON_DETECTION_RUN_TIMER = name(ReconDetector.class, "detection-run-timing");
    public static final String RECON_CANDIDATE_DISCOVERY_TIMER = name(ReconDetector.class, "candidate-discovery-timing");
    public static final String SPOOFING_ARP_DETECTION_RUN_TIMER = name(ArpSpoofingDetector.class, "detection-run-timing");
    public static final String SPOOFING_DHCP_DETECTION_RUN_TIMER = name(DhcpSpoofingDetector.class, "detection-run-timing");
    public static final String SPOOFING_NAMERES_DETECTION_RUN_TIMER = name(NameResolutionSpoofingDetector.class, "detection-run-timing");
    public static final String SPOOFING_DNS_DETECTION_RUN_TIMER = name(DnsSpoofingDetector.class, "detection-run-timing");
    public static final String DNS_TUNNEL_DETECTION_RUN_TIMER = name(DnsTunnelDetector.class, "detection-run-timing");
    public static final String SEGMENTATION_RUN_TIMER = name(SegmentationEngine.class, "run-timing");
    public static final String SEGMENTATION_CHUNK_TIMER = name(SegmentationEngine.class, "window-timing");
    public static final String SEGMENTATION_RESTAMP_TIMER = name(SegmentationEngine.class, "restamp-timing");
    public static final String INTERNAL_ADDRESS_REWRITE_TIMER = name(InternalAddressRewrites.class, "rewrite-timing");
    public static final String SEGMENTATION_BACKFILL_TIMER = name(SegmentationEngine.class, "backfill-timing");
    public static final String SEGMENTATION_SESSIONS_METER = name(SegmentationEngine.class, "sessions-read");
    public static final String SEGMENTATION_FLOWS_METER = name(SegmentationEngine.class, "flows-written");
    public static final String SEGMENTATION_FINDINGS_METER = name(SegmentationEngine.class, "findings-opened");
    public static final String SEGMENTATION_ALERTS_METER = name(SegmentationEngine.class, "alerts-raised");
    public static final String SEGMENTATION_LAG_SECONDS = name(SegmentationEngine.class, "lag-seconds");
    public static final String IDENTITY_DUPLICATE_MAC_DETECTION_RUN_TIMER = name(DuplicateMacDetector.class, "detection-run-timing");
    public static final String IDENTITY_CHANGE_DETECTION_RUN_TIMER = name(IdentityChangeDetector.class, "detection-run-timing");
    public static final String IDENTITY_SUCCESSOR_DETECTION_RUN_TIMER = name(AssetSuccessorDetector.class, "detection-run-timing");
    public static final String DEVICE_RECOGNITION_EVALUATION_RUN_TIMER = name(RecognitionEvaluator.class, "evaluation-run-timing");
    public static final String DEVICE_RECOGNITION_VAMPIRE_ALERT_RUN_TIMER = name(VampireAlerts.class, "alert-run-timing");
    public static final String ROUTER_DETECTION_RUN_TIMER = name(RouterDetector.class, "detection-run-timing");
    public static final String UAV_CONNECT_TYPE_LOOKUP_TIMING = name(Uav.class, "connect-type-lookup-timing");

    public static final String MONITOR_EXECUTION_TIMER_BASE = name(MonitorExecutionTaskHandler.class, "execution-timer-");
    // Prefix of the per-monitor execution timers as written to the node metrics tables. Followed by the monitor UUID.
    public static final String MONITOR_EXECUTION_TIMER_DATABASE_PREFIX = "monitor_execution_";

    public static final String TIMELINES_BSSIDS_TOTAL_CALCULATION_TIMER = name(Dot11BSSIDTimelineCalculationTaskHandler.class, "total-calculation-timing");
    public static final String TIMELINES_BSSIDS_INDIVIDUAL_CALCULATION_TIMER = name(Dot11BSSIDTimelineCalculationTaskHandler.class, "individual-calculation-timing");
    public static final String TIMELINES_SSIDS_TOTAL_CALCULATION_TIMER = name(Dot11SSIDTimelineCalculationTaskHandler.class, "total-calculation-timing");
    public static final String TIMELINES_SSIDS_INDIVIDUAL_CALCULATION_TIMER = name(Dot11SSIDTimelineCalculationTaskHandler.class, "individual-calculation-timing");

}
