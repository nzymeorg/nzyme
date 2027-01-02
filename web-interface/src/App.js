import React, {createContext, useEffect, useState} from 'react'
import isEqual from 'lodash/isEqual'

import {
  BrowserRouter as Router,
  Routes,
  Route
} from 'react-router-dom'

import NavigationBar from './components/layout/NavigationBar'
import ScrollToTop from './components/layout/ScrollToTop'
import SessionInfoRefresh from './components/layout/SessionInfoRefresh'
import BriefingPage from './components/briefing/BriefingPage'
import NotConnectedPage from './components/misc/NotConnectedPage'
import NotFoundPage from './components/misc/NotFoundPage'
import ApiRoutes from './util/ApiRoutes'
import Footer from './components/layout/Footer'
import LoginPage from './components/system/authentication/LoginPage'
import Store from './util/Store'
import PingService from './services/PingService'
import Sidebar from './components/layout/Sidebar'
import VersionPage from './components/system/VersionPage'
import DarkMode from './components/layout/DarkMode'
import TapsPage from './components/system/taps/TapsPage'
import TapDetailsPage from './components/system/taps/details/TapDetailsPage'
import TapMetricsDetailsPage from './components/system/taps/details/metrics/TapMetricsDetailsPage'
import DNSOverviewPage from './components/ethernet/dns/DNSOverviewPage'
import CryptoSummaryPage from './components/system/crypto/CryptoSummaryPage'
import MonitoringPage from './components/system/monitoring/MonitoringPage'
import PrometheusMetricsPage from './components/system/monitoring/prometheus/PrometheusMetricsPage'
import NodesPage from "./components/system/cluster/nodes/NodesPage";
import NodeDetailsPage from "./components/system/cluster/nodes/details/NodeDetailsPage";
import HealthPage from "./components/system/health/HealthPage";
import TLSCertificateDetailsPage from "./components/system/crypto/tls/TLSCertificateDetailsPage";
import TLSWildcardCertificateUploadPage from "./components/system/crypto/tls/wildcard/TLSWildcardCertificateUploadPage";
import TLSWildcardCertificateEditPage from "./components/system/crypto/tls/wildcard/TLSWildcardCertificateEditPage";
import MessagingPage from "./components/system/cluster/messaging/MessagingPage";
import AuthenticationPage from "./components/system/authentication/management/AuthenticationPage";
import CreateOrganizationPage from "./components/system/authentication/management/organizations/CreateOrganizationPage";
import OrganizationDetailsPage from "./components/system/authentication/management/organizations/OrganizationDetailsPage";
import EditOrganizationPage from "./components/system/authentication/management/organizations/EditOrganizationPage";
import TenantDetailsPage from "./components/system/authentication/management/tenants/TenantDetailsPage";
import CreateTenantPage from "./components/system/authentication/management/tenants/CreateTenantPage";
import EditTenantPage from "./components/system/authentication/management/tenants/EditTenantPage";
import CreateTenantUserPage from "./components/system/authentication/management/users/CreateTenantUserPage";
import CreateTapPermissionPage from "./components/system/authentication/management/taps/CreateTapPermissionPage";
import TenantUserDetailsPage from "./components/system/authentication/management/users/TenantUserDetailsPage";
import TapPermissionDetailsPage from "./components/system/authentication/management/taps/TapPermissionDetailsPage";
import EditTapPermissionsPage from "./components/system/authentication/management/taps/EditTapPermissionsPage";
import EditTenantUserPage from "./components/system/authentication/management/users/EditTenantUserPage";
import SetupWizardPage from "./components/setup/SetupWizardPage";
import AuthenticationService from "./services/AuthenticationService";
import MFASetupPage from "./components/system/authentication/MFASetupPage";
import MFAEntryPage from "./components/system/authentication/MFAEntryPage";
import SuperAdminDetailsPage from "./components/system/authentication/management/users/superadmins/SuperAdminDetailsPage";
import EditSuperAdminPage from "./components/system/authentication/management/users/superadmins/EditSuperAdminPage";
import CreateSuperAdminPage from "./components/system/authentication/management/users/superadmins/CreateSuperAdminPage";
import InitializingPage from "./components/misc/InitializingPage";
import CreateOrganizationAdministratorPage
  from "./components/system/authentication/management/users/orgadmins/CreateOrganizationAdministratorPage";
import OrganizationAdminDetailsPage
  from "./components/system/authentication/management/users/orgadmins/OrganizationAdminDetailsPage";
import EditOrganizationAdminPage
  from "./components/system/authentication/management/users/orgadmins/EditOrganizationAdminPage";
import IntegrationsPage from "./components/system/integrations/IntegrationsPage";
import UserProfilePage from "./components/userprofile/UserProfilePage";
import ChangeOwnPasswordPage from "./components/userprofile/ChangeOwnPasswordPage";
import EventsPage from "./components/system/events/EventsPage";
import EventSubscriptionDetailsPage from "./components/system/events/subscriptions/EventSubscriptionDetailsPage";
import CreateOrganizationActionPage
  from "./components/system/authentication/management/organizations/events/actions/CreateOrganizationActionPage";
import OrganizationActionDetailsPage
  from "./components/system/authentication/management/organizations/events/actions/OrganizationActionDetailsPage";
import EditOrganizationActionPage
  from "./components/system/authentication/management/organizations/events/actions/EditOrganizationActionPage";
import ActionDetailsPage from "./components/system/events/actions/ActionDetailsPage";
import CreateActionPage from "./components/system/events/actions/CreateActionPage";
import EditActionPage from "./components/system/events/actions/EditActionPage";
import OrganizationEventSubscriptionDetailsPage
  from "./components/system/authentication/management/organizations/events/subscriptions/OrganizationEventSubscriptionDetailsPage";
import BSSIDsPage from "./components/dot11/bssids/BSSIDsPage";
import DatabasePage from "./components/system/database/DatabasePage";
import DatabaseHealthPage from "./components/system/database/health/DatabaseHealthPage";
import DatabaseSettingsPage from "./components/system/database/settings/DatabaseSettingsPage";
import SSIDDetailsPage from "./components/dot11/bssids/ssids/SSIDDetailsPage";
import ClientsPage from "./components/dot11/clients/ClientsPage";
import BeaconsPage from "./components/ethernet/beacons/BeaconsPage";
import BeaconDetailsPage from "./components/ethernet/beacons/BeaconDetailsPage";
import BeaconsSettingsPage from "./components/ethernet/beacons/BeaconsSettingsPage";
import BeaconExclusionsPage from "./components/ethernet/beacons/exclusions/BeaconExclusionsPage";
import CreateBeaconExclusionPage from "./components/ethernet/beacons/exclusions/CreateBeaconExclusionPage";
import EditBeaconExclusionPage from "./components/ethernet/beacons/exclusions/EditBeaconExclusionPage";
import BeaconExclusionDetailsPage from "./components/ethernet/beacons/exclusions/BeaconExclusionDetailsPage";
import ClientDetailsPage from "./components/dot11/clients/ClientDetailsPage";
import BSSIDDetailsPage from "./components/dot11/bssids/BSSIDDetailsPage";
import SearchResultPage from "./components/search/SearchResultPage";
import Dot11MonitoringPage from "./components/dot11/monitoring/Dot11MonitoringPage";
import CreateMonitoredNetworkPage from "./components/dot11/monitoring/CreateMonitoredNetworkPage";
import MonitoredNetworkDetailsPage from "./components/dot11/monitoring/MonitoredNetworkDetailsPage";
import MonitoredNetworkConfigurationImportPage
  from "./components/dot11/monitoring/import/MonitoredNetworkConfigurationImportPage";
import AlertsPage from "./components/alerts/AlertsPage";
import AlertDetailsPage from "./components/alerts/AlertDetailsPage";
import AlertSubscriptionsPage from "./components/alerts/subscriptions/AlertSubscriptionsPage";
import AlertSubscriptionDetailsPage from "./components/alerts/subscriptions/AlertSubscriptionDetailsPage";
import ConnectBanditDetailsPage from "./components/dot11/bandits/ConnectBanditDetailsPage";
import BanditDefinitionsPage from "./components/dot11/bandits/BanditDefinitionsPage";
import BanditDetectionDetailsPage from "./components/dot11/bandits/BanditDetectionDetailsPage";
import BanditsSettingsPage from "./components/dot11/bandits/BanditsSettingsPage";
import BanditExclusionsPage from "./components/dot11/bandits/exclusions/BanditExclusionsPage";
import CreateBanditExclusionPage from "./components/dot11/bandits/exclusions/CreateBanditExclusionPage";
import EditBanditExclusionPage from "./components/dot11/bandits/exclusions/EditBanditExclusionPage";
import BanditExclusionDetailsPage from "./components/dot11/bandits/exclusions/BanditExclusionDetailsPage";
import CreateCustomBanditPage from "./components/dot11/bandits/CreateCustomBanditPage";
import CustomBanditDetailsPage from "./components/dot11/bandits/CustomBanditDetailsPage";
import EditCustomBanditPage from "./components/dot11/bandits/EditCustomBanditPage";
import DiscoPage from "./components/dot11/disco/DiscoPage";
import DiscoAnomaliesPage from "./components/dot11/disco/anomalies/DiscoAnomaliesPage";
import DiscoAnomalyDetailsPage from "./components/dot11/disco/anomalies/DiscoAnomalyDetailsPage";
import DiscoSettingsPage from "./components/dot11/disco/DiscoSettingsPage";
import AdvertisementAnomaliesPage from "./components/dot11/bssids/anomalies/AdvertisementAnomaliesPage";
import AdvertisementAnomalyDetailsPage from "./components/dot11/bssids/anomalies/AdvertisementAnomalyDetailsPage";
import CreateAdvertisementExclusionPage from "./components/dot11/bssids/anomalies/exclusions/CreateAdvertisementExclusionPage";
import AdvertisementExclusionDetailsPage from "./components/dot11/bssids/anomalies/exclusions/AdvertisementExclusionDetailsPage";
import EditAdvertisementExclusionPage from "./components/dot11/bssids/anomalies/exclusions/EditAdvertisementExclusionPage";
import BSSIDsSettingsPage from "./components/dot11/bssids/BSSIDsSettingsPage";
import WifiDeviceDefinitionsPage from "./components/dot11/bssids/devices/DeviceDefinitionsPage";
import WifiDeviceDefinitionDetailsPage from "./components/dot11/bssids/devices/DeviceDefinitionDetailsPage";
import CreateDeviceExclusionPage from "./components/dot11/bssids/devices/exclusions/CreateDeviceExclusionPage";
import EditDeviceExclusionPage from "./components/dot11/bssids/devices/exclusions/EditDeviceExclusionPage";
import DeviceExclusionDetailsPage from "./components/dot11/bssids/devices/exclusions/DeviceExclusionDetailsPage";
import DiscoSignalPage from "./components/dot11/disco/signal/DiscoSignalPage";
import ChannelSwitchesPage from "./components/dot11/channelswitches/ChannelSwitchesPage";
import ChannelSwitchAnomaliesPage from "./components/dot11/channelswitches/anomalies/ChannelSwitchAnomaliesPage";
import ChannelSwitchAnomalyDetailsPage from "./components/dot11/channelswitches/anomalies/ChannelSwitchAnomalyDetailsPage";
import ChannelSwitchSettingsPage from "./components/dot11/channelswitches/ChannelSwitchSettingsPage";
import ChannelSwitchSignalPage from "./components/dot11/channelswitches/ChannelSwitchSignalPage";
import ChannelSwitchConfigurationPage from "./components/dot11/monitoring/ChannelSwitchConfigurationPage";
import SignalTrackConfigurationPage from "./components/dot11/monitoring/SignalTrackConfigurationPage";
import ConfigureDiscoDetectionMethodPage
  from "./components/dot11/monitoring/disco/configuration/ConfigureDiscoDetectionMethodPage";
import AuthenticationSettingsPage from "./components/system/authentication/management/AuthenticationSettingsPage";
import MacAddressContextPage from "./components/context/macs/MacAddressContextPage";
import CreateMacAddressContextPage from "./components/context/macs/CreateMacAddressContextPage";
import MacAddressContextDetailsPage from "./components/context/macs/MacAddressContextDetailsPage";
import EditMacAddressContextPage from "./components/context/macs/EditMacAddressContextPage";
import SimilarSSIDConfigurationPage from "./components/dot11/monitoring/SimilarSSIDConfigurationPage";
import RestrictedSubstringsConfigurationPage from "./components/dot11/monitoring/RestrictedSubstringsConfigurationPage";
import LookAndFeelPage from "./components/system/lookandfeel/LookAndFeelPage";
import IPAddressDetailsPage from "./components/ethernet/l4/ip/IPAddressDetailsPage";
import SOCKSTunnelsPage from "./components/ethernet/tunnels/socks/SOCKSTunnelsPage";
import VPNTunnelsPage from "./components/ethernet/tunnels/vpn/VPNTunnelsPage";
import SSHSessionsPage from "./components/ethernet/remote/ssh/SSHSessionsPage";
import TLSSessionsPage from "./components/ethernet/tls/TLSSessionsPage";
import TLSCertificatesPage from "./components/ethernet/tls/TLSCertificatesPage";
import TLSSessionDetailsPage from "./components/ethernet/tls/TLSSessionDetailsPage";
import EthernetTLSCertificateDetailsPage from "./components/ethernet/tls/TLSCertificateDetailsPage";
import DNSTransactionLogsPage from "./components/ethernet/dns/logs/DNSTransactionLogsPage";
import ConnectPage from "./components/system/connect/ConnectPage";
import BluetoothDevicesPage from "./components/bluetooth/devices/BluetoothDevicesPage";
import SOCKSTunnelDetailsPage from "./components/ethernet/tunnels/socks/SOCKSTunnelDetailsPage";
import VPNTunnelDetailsPage from "./components/ethernet/tunnels/vpn/VPNTunnelDetailsPage";
import VPNSettingsPage from "./components/ethernet/tunnels/vpn/VPNSettingsPage";
import Ipv6TransitionTunnelsPage from "./components/ethernet/tunnels/ipv6transition/Ipv6TransitionTunnelsPage";
import Ipv6TransitionTunnelDetailsPage from "./components/ethernet/tunnels/ipv6transition/Ipv6TransitionTunnelDetailsPage";
import DnsTunnelsPage from "./components/ethernet/dns/tunnels/DnsTunnelsPage";
import DnsTunnelFindingDetailsPage from "./components/ethernet/dns/tunnels/DnsTunnelFindingDetailsPage";
import DnsTunnelSettingsPage from "./components/ethernet/dns/tunnels/DnsTunnelSettingsPage";
import DnsTunnelExclusionsPage from "./components/ethernet/dns/tunnels/exclusions/DnsTunnelExclusionsPage";
import CreateDnsTunnelExclusionPage from "./components/ethernet/dns/tunnels/exclusions/CreateDnsTunnelExclusionPage";
import DnsTunnelExclusionDetailsPage from "./components/ethernet/dns/tunnels/exclusions/DnsTunnelExclusionDetailsPage";
import EditDnsTunnelExclusionPage from "./components/ethernet/dns/tunnels/exclusions/EditDnsTunnelExclusionPage";
import SSHSessionDetailsPage from "./components/ethernet/remote/ssh/SSHSessionDetailsPage";
import VNCSessionsPage from "./components/ethernet/remote/vnc/VNCSessionsPage";
import SNMPPage from "./components/ethernet/remote/snmp/SNMPPage";
import SNMPPairDetailsPage from "./components/ethernet/remote/snmp/SNMPPairDetailsPage";
import VNCSessionDetailsPage from "./components/ethernet/remote/vnc/VNCSessionDetailsPage";
import RDPSessionsPage from "./components/ethernet/remote/rdp/RDPSessionsPage";
import RemoteAccessSessionsPage from "./components/ethernet/remote/protocols/RemoteAccessSessionsPage";
import RemoteAccessSessionDetailsPage from "./components/ethernet/remote/protocols/RemoteAccessSessionDetailsPage";
import {REMOTE_ACCESS_PROTOCOLS} from "./components/ethernet/remote/protocols/RemoteAccessProtocols";
import RDPSessionDetailsPage from "./components/ethernet/remote/rdp/RDPSessionDetailsPage";
import L4OverviewPage from "./components/ethernet/l4/L4OverviewPage";
import BluetoothDeviceDetailsPage from "./components/bluetooth/devices/BluetoothDeviceDetailsPage";
import BanditsPage from "./components/dot11/bandits/BanditsPage";
import ProbeRequestsPage from "./components/dot11/monitoring/probereq/ProbeRequestsPage";
import CreateProbeRequestPage from "./components/dot11/monitoring/probereq/CreateProbeRequestPage";
import EditProbeRequestPage from "./components/dot11/monitoring/probereq/EditProbeRequestPage";
import SSIDMonitoringPage from "./components/dot11/monitoring/ssid/SSIDMonitoringPage";
import MonitoredClientsConfigurationPage from "./components/dot11/monitoring/clients/MonitoredClientsConfigurationPage";
import SubsystemsPage from "./components/system/subsystems/SubsystemsPage";
import ProtectedRoute from "./components/misc/ProtectedRoute";
import {userHasPermission, userHasSubsystem} from "./util/Tools";
import OrganizationTenantsPage
  from "./components/system/authentication/management/organizations/OrganizationTenantsPage";
import OrganizationAdministratorsPage
  from "./components/system/authentication/management/organizations/OrganizationAdministratorsPage";
import OrganizationEventsAndActionsPage
  from "./components/system/authentication/management/organizations/OrganizationEventsAndActionsPage";
import OrganizationDatabasePage
  from "./components/system/authentication/management/organizations/OrganizationDatabasePage";
import TenantUsersPage from "./components/system/authentication/management/tenants/TenantUsersPage";
import TenantTapsPage from "./components/system/authentication/management/tenants/TenantTapsPage";
import TenantDatabasePage from "./components/system/authentication/management/tenants/TenantDatabasePage";
import UavsPage from "./components/uav/UavsPage";
import UavDetailsPage from "./components/uav/UavDetailsPage";
import UavMonitoringPage from "./components/uav/monitoring/UavMonitoringPage";
import UavTypesPage from "./components/uav/types/UavTypesPage";
import CreateCustomTypePage from "./components/uav/types/CreateCustomTypePage";
import TenantIntegrationsPage from "./components/system/authentication/management/tenants/integrations/TenantIntegrationsPage";
import OrganizationQuotasPage from "./components/system/authentication/management/organizations/OrganizationQuotasPage";
import TenantQuotasPage from "./components/system/authentication/management/tenants/TenantQuotasPage";
import TenantMonitorPerformancePage from "./components/system/authentication/management/tenants/TenantMonitorPerformancePage";
import DisconnectedClientsPage from "./components/dot11/clients/DisconnectedClientsPage";
import EditCustomTypePage from "./components/uav/types/EditCustomTypePage";
import EthernetAssetsPage from "./components/ethernet/assets/EthernetAssetsPage";
import DHCPTransactionsPage from "./components/ethernet/assets/dhcp/DHCPTransactionsPage";
import DHCPTransactionDetailsPage from "./components/ethernet/assets/dhcp/DHCPTransactionDetailsPage";
import GlobalTenantSelectorForm from "./components/system/tenantselector/GlobalTenantSelectorForm";
import AssetDetailsPage from "./components/ethernet/assets/AssetDetailsPage";
import AssetExportPage from "./components/ethernet/assets/export/AssetExportPage";
import ARPPacketsPage from "./components/ethernet/assets/arp/ARPPacketsPage";
import NDPMessagesPage from "./components/ethernet/assets/ndp/NDPMessagesPage";
import NDPRouterAdvertisementsPage from "./components/ethernet/assets/ndp/NDPRouterAdvertisementsPage";
import ReconScansPage from "./components/ethernet/recon/ReconScansPage";
import ReconScanDetailsPage from "./components/ethernet/recon/ReconScanDetailsPage";
import ReconSettingsPage from "./components/ethernet/recon/ReconSettingsPage";
import ReconExclusionsPage from "./components/ethernet/recon/exclusions/ReconExclusionsPage";
import CreateReconExclusionPage from "./components/ethernet/recon/exclusions/CreateReconExclusionPage";
import ReconExclusionDetailsPage from "./components/ethernet/recon/exclusions/ReconExclusionDetailsPage";
import EditReconExclusionPage from "./components/ethernet/recon/exclusions/EditReconExclusionPage";
import ReconFingerprintingPage from "./components/ethernet/recon/ReconFingerprintingPage";
import ReconProbedHostsPage from "./components/ethernet/recon/ReconProbedHostsPage";
import ReconProbedHostDetailsPage from "./components/ethernet/recon/ReconProbedHostDetailsPage";
import ArpSpoofingPage from "./components/ethernet/spoofing/ArpSpoofingPage";
import ArpSpoofingFindingDetailsPage from "./components/ethernet/spoofing/ArpSpoofingFindingDetailsPage";
import DhcpSpoofingPage from "./components/ethernet/spoofing/DhcpSpoofingPage";
import DhcpSpoofingFindingDetailsPage from "./components/ethernet/spoofing/DhcpSpoofingFindingDetailsPage";
import NameResolutionSpoofingPage from "./components/ethernet/spoofing/NameResolutionSpoofingPage";
import NameResolutionSpoofingFindingDetailsPage from "./components/ethernet/spoofing/NameResolutionSpoofingFindingDetailsPage";
import DnsSpoofingPage from "./components/ethernet/spoofing/DnsSpoofingPage";
import DnsSpoofingFindingDetailsPage from "./components/ethernet/spoofing/DnsSpoofingFindingDetailsPage";
import SpoofingSettingsPage from "./components/ethernet/spoofing/SpoofingSettingsPage";
import SpoofingExclusionsPage from "./components/ethernet/spoofing/exclusions/SpoofingExclusionsPage";
import CreateSpoofingExclusionPage from "./components/ethernet/spoofing/exclusions/CreateSpoofingExclusionPage";
import SpoofingExclusionDetailsPage from "./components/ethernet/spoofing/exclusions/SpoofingExclusionDetailsPage";
import EditSpoofingExclusionPage from "./components/ethernet/spoofing/exclusions/EditSpoofingExclusionPage";
import IcmpTrafficPage from "./components/ethernet/icmp/IcmpTrafficPage";
import IcmpRedirectsPage from "./components/ethernet/icmp/IcmpRedirectsPage";
import IcmpTraceroutesPage from "./components/ethernet/icmp/IcmpTraceroutesPage";
import IcmpUnreachablesPage from "./components/ethernet/icmp/IcmpUnreachablesPage";
import IcmpUnreachableHostsPage from "./components/ethernet/icmp/IcmpUnreachableHostsPage";
import IcmpTunnelsPage from "./components/ethernet/icmp/IcmpTunnelsPage";
import IcmpRedirectDetailsPage from "./components/ethernet/icmp/IcmpRedirectDetailsPage";
import IcmpTracerouteDetailsPage from "./components/ethernet/icmp/IcmpTracerouteDetailsPage";
import IcmpTunnelDetailsPage from "./components/ethernet/icmp/IcmpTunnelDetailsPage";
import IcmpSettingsPage from "./components/ethernet/icmp/IcmpSettingsPage";
import IcmpExclusionsPage from "./components/ethernet/icmp/exclusions/IcmpExclusionsPage";
import CreateIcmpExclusionPage from "./components/ethernet/icmp/exclusions/CreateIcmpExclusionPage";
import IcmpExclusionDetailsPage from "./components/ethernet/icmp/exclusions/IcmpExclusionDetailsPage";
import EditIcmpExclusionPage from "./components/ethernet/icmp/exclusions/EditIcmpExclusionPage";
import TCPSessionDetailsPage from "./components/ethernet/l4/tcp/TCPSessionDetailsPage";
import UDPSessionDetailsPage from "./components/ethernet/l4/udp/UDPSessionDetailsPage";
import EthernetAssetsSettingsPage from "./components/ethernet/assets/EthernetAssetsSettingsPage";
import DHCPFingerprintExclusionsPage from "./components/ethernet/assets/dhcp/exclusions/DHCPFingerprintExclusionsPage";
import CreateDHCPFingerprintExclusionPage from "./components/ethernet/assets/dhcp/exclusions/CreateDHCPFingerprintExclusionPage";
import DHCPFingerprintExclusionDetailsPage from "./components/ethernet/assets/dhcp/exclusions/DHCPFingerprintExclusionDetailsPage";
import EditDHCPFingerprintExclusionPage from "./components/ethernet/assets/dhcp/exclusions/EditDHCPFingerprintExclusionPage";
import AssetIdentityPage from "./components/ethernet/assets/identity/AssetIdentityPage";
import DuplicateMacFindingDetailsPage from "./components/ethernet/assets/identity/DuplicateMacFindingDetailsPage";
import IdentityChangeFindingDetailsPage from "./components/ethernet/assets/identity/IdentityChangeFindingDetailsPage";
import AssetLinkDetailsPage from "./components/ethernet/assets/identity/AssetLinkDetailsPage";
import AssetIdentityExclusionsPage from "./components/ethernet/assets/identity/exclusions/AssetIdentityExclusionsPage";
import CreateAssetIdentityExclusionPage from "./components/ethernet/assets/identity/exclusions/CreateAssetIdentityExclusionPage";
import AssetIdentityExclusionDetailsPage from "./components/ethernet/assets/identity/exclusions/AssetIdentityExclusionDetailsPage";
import EditAssetIdentityExclusionPage from "./components/ethernet/assets/identity/exclusions/EditAssetIdentityExclusionPage";
import DeviceDefinitionsPage from "./components/ethernet/assets/recognition/DeviceDefinitionsPage";
import DeviceDefinitionDetailsPage from "./components/ethernet/assets/recognition/DeviceDefinitionDetailsPage";
import VampiresPage from "./components/ethernet/assets/recognition/VampiresPage";
import VampiresOnNetworkPage from "./components/ethernet/vampires/VampiresOnNetworkPage";
import DeviceRecognitionExclusionsPage from "./components/ethernet/assets/recognition/exclusions/DeviceRecognitionExclusionsPage";
import CreateDeviceRecognitionExclusionPage from "./components/ethernet/assets/recognition/exclusions/CreateDeviceRecognitionExclusionPage";
import DeviceRecognitionExclusionDetailsPage from "./components/ethernet/assets/recognition/exclusions/DeviceRecognitionExclusionDetailsPage";
import EditDeviceRecognitionExclusionPage from "./components/ethernet/assets/recognition/exclusions/EditDeviceRecognitionExclusionPage";
import {NTPOverviewPage} from "./components/ethernet/time/ntp/NTPOverviewPage";
import NTPTransactionDetailsPage from "./components/ethernet/time/ntp/NTPTransactionDetailsPage";
import Dot11MonitorsPage from "./components/dot11/monitoring/Dot11MonitorsPage";
import MonitorDetailsPage from "./components/monitors/MonitorDetailsPage";
import OrganizationSubsystemsPage
  from "./components/system/authentication/management/organizations/OrganizationSubsystemsPage";
import TenantSubsystemsPage from "./components/system/authentication/management/tenants/TenantSubsystemsPage";
import TenantDashboardsPage from "./components/system/authentication/management/tenants/TenantDashboardsPage";
import EditMonitorPage from "./components/monitors/EditMonitorPage";
import ConnectMonitorDefinitionPage from "./components/monitors/connect/ConnectMonitorDefinitionPage";
import CreateMonitorExclusionPage from "./components/monitors/exclusions/CreateMonitorExclusionPage";
import EditMonitorExclusionPage from "./components/monitors/exclusions/EditMonitorExclusionPage";
import MonitorExclusionDetailsPage from "./components/monitors/exclusions/MonitorExclusionDetailsPage";
import Toast from "./components/misc/Toast";
import BSSIDTimelinePage from "./components/dot11/bssids/BSSIDTimelinePage";
import LocationsOverviewPage from "./components/locations/LocationsOverviewPage";
import DashboardsPage from "./components/dashboards/DashboardsPage";
import CreateDashboardPage from "./components/dashboards/CreateDashboardPage";
import DashboardDetailsPage from "./components/dashboards/DashboardDetailsPage";
import EditDashboardPage from "./components/dashboards/EditDashboardPage";
import DashboardViewPage from "./components/dashboards/DashboardViewPage";
import DisplaysPage from "./components/dashboards/displays/DisplaysPage";
import CreateDisplayPage from "./components/dashboards/displays/CreateDisplayPage";
import DisplayDetailsPage from "./components/dashboards/displays/DisplayDetailsPage";
import EditDisplayPage from "./components/dashboards/displays/EditDisplayPage";
import LocationDetailsPage from "./components/locations/LocationDetailsPage";
import BuildingPage from "./components/locations/building/BuildingPage";
import CreateLocationPage from "./components/locations/management/CreateLocationPage";
import EditLocationPage from "./components/locations/management/EditLocationPage";
import SSIDTimelinePage from "./components/dot11/bssids/ssids/SSIDTimelinePage";
import RTSPStreamsPage from "./components/ethernet/streams/rtsp/RTSPStreamsPage";
import STUNDiscoveriesPage from "./components/ethernet/nat/traversal/stun_discoveries/STUNDiscoveriesPage";
import STUNConnectionsPage from "./components/ethernet/nat/traversal/stun_connections/STUNConnectionsPage";
import STUNConnectionDetailsPage from "./components/ethernet/nat/traversal/stun_connections/STUNConnectionDetailsPage";
import PortalIntegrityPage from "./components/ethernet/portalintegrity/PortalIntegrityPage";
import PortalIntegrityReportDetailsPage from "./components/ethernet/portalintegrity/PortalIntegrityReportDetailsPage";
import PortalIntegrityControlUrlDetailsPage from "./components/ethernet/portalintegrity/PortalIntegrityControlUrlDetailsPage";
import RTSPStreamDetailsPage from "./components/ethernet/streams/rtsp/RTSPStreamDetailsPage";
import BluetoothMonitorsPage from "./components/bluetooth/monitoring/BluetoothMonitorsPage";
import EthernetMonitorsPage from "./components/ethernet/monitoring/EthernetMonitorsPage";
import WebRTCSessionsPage from "./components/ethernet/streams/webrtc/WebRTCSessionsPage";
import WebRTCSessionDetailsPage from "./components/ethernet/streams/webrtc/WebRTCSessionDetailsPage";
import NetworksContextPage from "./components/context/networks/NetworkContextPage";
import CreateNetworkContextPage from "./components/context/networks/CreateNetworkContextPage";
import NetworkContextDetailsPage from "./components/context/networks/NetworkContextDetailsPage";
import EditNetworkContextPage from "./components/context/networks/EditNetworkContextPage";
import L4SessionsPage from "./components/ethernet/l4/L4SessionsPage";
import L4SettingsPage from "./components/ethernet/l4/settings/L4SettingsPage";
import TopologyPage from "./components/ethernet/topology/TopologyPage";
import SegmentationOverviewPage from "./components/ethernet/segmentation/overview/SegmentationOverviewPage";
import SegmentsPage from "./components/ethernet/segmentation/segments/SegmentsPage";
import CreateSegmentPage from "./components/ethernet/segmentation/segments/CreateSegmentPage";
import SegmentDetailsPage from "./components/ethernet/segmentation/segments/SegmentDetailsPage";
import EditSegmentPage from "./components/ethernet/segmentation/segments/EditSegmentPage";
import SegmentationPoliciesPage from "./components/ethernet/segmentation/policies/SegmentationPoliciesPage";
import CreateSegmentationPolicyPage from "./components/ethernet/segmentation/policies/CreateSegmentationPolicyPage";
import SegmentationPolicyDetailsPage from "./components/ethernet/segmentation/policies/SegmentationPolicyDetailsPage";
import EditSegmentationPolicyPage from "./components/ethernet/segmentation/policies/EditSegmentationPolicyPage";
import SegmentationFindingsPage from "./components/ethernet/segmentation/findings/SegmentationFindingsPage";
import SegmentationFindingDetailsPage from "./components/ethernet/segmentation/findings/SegmentationFindingDetailsPage";
import SegmentationSettingsPage from "./components/ethernet/segmentation/settings/SegmentationSettingsPage";
import AssetTagsPage from "./components/ethernet/assets/tags/AssetTagsPage";
import CreateAssetTagPage from "./components/ethernet/assets/tags/CreateAssetTagPage";
import EditAssetTagPage from "./components/ethernet/assets/tags/EditAssetTagPage";
import {clearSearchReturn} from "./components/search/searchReturn";
import {rememberedTenantSelection, rememberTenantSelection} from "./components/system/tenantselector/rememberedTenantSelection";
import RememberedTenantSelectionRestore from "./components/system/tenantselector/RememberedTenantSelectionRestore";

const pingService = new PingService();
const authenticationService = new AuthenticationService();

const isAuthenticated = function() {
  return Store.get("sessionid") !== undefined;
}

const isDarkMode = function() {
  return Store.get("dark_mode") === undefined ? false : Store.get("dark_mode");
}

const isNarrowMode = function() {
  return Store.get("narrow_mode") === undefined ? false : Store.get("narrow_mode");
}

export const AppContext = createContext(null);
export const UserContext = createContext(null);
export const TapContext = createContext(null);
export const AlertContext = createContext(null);

function App() {

  const [revision, setRevision] = useState(new Date());
  const [apiConnected, setApiConnected] = useState(true);
  const [authenticated, setAuthenticated] = useState(isAuthenticated());
  const [darkModeEnabled, setDarkModeEnabled] = useState(isDarkMode());
  const [narrowModeEnabled, setNarrowModeEnabled] = useState(isNarrowMode());
  const [mfaRequired, setMfaRequired] = useState(true);
  const [mfaSetup, setMfaSetup] = useState(false);
  const [mfaEntryExpiresAt, setMfaEntryExpiresAt] = useState(null);
  const [nzymeInformation, setNzymeInformation] = useState(null);
  const [userInformation, setUserInformation] = useState(null);
  const [alertInformation, setAlertInformation] = useState(null);
  const [branding, setBranding] = useState(null);
  const [selectedTaps, setSelectedTaps] = useState(Store.get("selected_taps"));
  const [tapSelectorEnabled, setTapSelectorEnabled] = useState(false);

  const [selectedOrganization, setSelectedOrganization] = useState(null);
  const [selectedTenant, setSelectedTenant] = useState(false);
  const [tenantRestoreSkippedFor, setTenantRestoreSkippedFor] = useState(null);

  const onTenantSelectionMade = (organization, tenant) => {
    setSelectedOrganization(organization);
    setSelectedTenant(tenant);
  }

  const saveTenantSelection = (organization = selectedOrganization, tenant = selectedTenant) => {
    Store.set("selected_organization", organization);
    Store.set("selected_tenant", tenant);
    rememberTenantSelection(userInformation, organization, tenant);
    setTenantRestoreSkippedFor(null);

    setRevision(new Date());
  }

  const [fullyLoaded, setFullyLoaded] = useState(false);

  const applySessionInfo = function(sessionInfo, background = false) {
    // Unchanged objects are kept, or every background refresh would make the pages load again.
    const next = (current, fresh) => background && isEqual(current, fresh) ? current : fresh;

    if (sessionInfo.user.has_mfa_disabled) {
      setMfaRequired(false);
    } else {
      setMfaRequired(sessionInfo.mfa_valid === false);
    }
    setMfaSetup(sessionInfo.mfa_setup);
    setMfaEntryExpiresAt(sessionInfo.mfa_entry_expires_at);
    setUserInformation((current) => next(current, sessionInfo.user));
    setBranding((current) => next(current, sessionInfo.branding));
    setAlertInformation((current) => next(current, {
      has_active_alerts: sessionInfo.has_active_alerts,
      health_indicator_level: sessionInfo.health_indicator_level
    }));
  }

  const fetchSessionInfo = function(callback) {
    if (isAuthenticated()) {
      authenticationService.fetchSessionInfo(Store.get("selected_organization"), Store.get("selected_tenant"),
        function (sessionInfo) {
        applySessionInfo(sessionInfo);

        callback();
      }, function() {
        Store.delete("sessionid");
        callback();
      });
    } else {
      setAuthenticated(false);
      callback();
    }
  }

  const refreshSessionInfo = function(signal) {
    authenticationService.fetchSessionInfo(Store.get("selected_organization"), Store.get("selected_tenant"),
      (sessionInfo) => applySessionInfo(sessionInfo, true), () => {}, signal);
  }

  // Background ping to keep session alive.
  useEffect(() => {
    const x = setInterval(() => {
      authenticationService.touchSession(setRevision);
    }, 15000);

    return () => {
      clearInterval(x);
    }
  }, []);

  useEffect(() => {
    pingService.ping(setApiConnected, setNzymeInformation, function() {
      fetchSessionInfo(function() {
        setAuthenticated(isAuthenticated());
        setDarkModeEnabled(isDarkMode());
        setNarrowModeEnabled(isNarrowMode());
        setFullyLoaded(true);
      });
    }, function () {
      setFullyLoaded(true);
    });
  }, [revision]);

  useEffect(() => {
    Store.set("dark_mode", darkModeEnabled);
    setRevision(new Date());
  }, [darkModeEnabled]);

  useEffect(() => {
    Store.set("narrow_mode", narrowModeEnabled);
    setRevision(new Date());
  }, [narrowModeEnabled]);

  const onLogout = (e) => {
    e.preventDefault()
    logout();
  }

  const logout = () => {
    authenticationService.deleteSession(function() {
      Store.delete('sessionid');
      clearSearchReturn();
      setRevision(new Date());
    });
  }

  if (!apiConnected) {
    // API not connected. Show error page.
    return (
        <div className="nzyme">
          <DarkMode enabled={false} />

          <Toast />
          <NotConnectedPage />
        </div>
    )
  }

  if (!fullyLoaded) {
    return <InitializingPage darkModeEnabled={darkModeEnabled} />
  }

  if (nzymeInformation && nzymeInformation.show_setup_wizard) {
    // API connected but initial setup not performed yet. Show initial onboarding.
    return (
        <div className="nzyme">
          <DarkMode enabled={false} />

          <Toast />

          <SetupWizardPage onActionCompleted={() => setRevision(new Date())} />
        </div>
    )
  }

  if (!authenticated) {
    // API connected but not authenticated. Show login page.

    // Clean up local storage.
    Store.delete("selected_organization");
    Store.delete("selected_tenant");

    return (
        <div className="nzyme">
          <DarkMode enabled={false} />

          <Toast />
          <LoginPage customImage={nzymeInformation.login_image} onActionCompleted={() => setRevision(new Date())} />
        </div>
    )
  } else {
    if (mfaRequired) {
      // Connected, authenticated but MFA not passed yet.
      if (mfaSetup) {
        // MFA is set up for this user. Show MFA challenge.
        return (
            <div className="nzyme">
              <Toast />

              <MFAEntryPage mfaEntryExpiresAt={mfaEntryExpiresAt}
                            customImage={nzymeInformation.login_image}
                            onActionCompleted={() => setRevision(new Date())}/>
            </div>
        )
      } else {
        // MFA is not set up for this user yet. Show setup page.
        return (
          <div className="nzyme">
            <Toast />

            <MFASetupPage customImage={nzymeInformation.login_image}
                          onActionCompleted={() => setRevision(new Date())} />
          </div>
        )
      }
    } else {
      // Show tenant selector for super- and org admins if no tenant selected.
      if (!Store.get("selected_organization") || !Store.get("selected_tenant")) {
        if (userInformation.is_superadmin || userInformation.is_orgadmin) {
          const remembered = tenantRestoreSkippedFor === userInformation.id
            ? null : rememberedTenantSelection(userInformation);

          if (remembered) {
            return <RememberedTenantSelectionRestore key={userInformation.id}
                                                     user={userInformation}
                                                     selection={remembered}
                                                     darkModeEnabled={darkModeEnabled}
                                                     onRestored={saveTenantSelection}
                                                     onSkipped={() => setTenantRestoreSkippedFor(userInformation.id)} />
          }

          return (
              <div className="nzyme">
                <DarkMode enabled={darkModeEnabled} />

                <UserContext.Provider value={userInformation}>
                  <div className="container">
                    <div className="row mt-5">
                      <div className="col-12">
                        <div className="card">
                          <div className="card-body">
                            <h1>Select Tenant</h1>

                            <p>
                              Select the tenant you want to use the web interface as. This does not affect your user&apos;s
                              privileges but is required to access tenant-specific dialogs and pages.
                            </p>

                            <p>
                              <strong>You can change the tenant at any time using the top navigation bar later.</strong>
                            </p>

                            <GlobalTenantSelectorForm onSelectionMade={onTenantSelectionMade}
                                                      onAutoSelect={saveTenantSelection} />

                            {selectedOrganization && selectedTenant ?
                              <button type="button" className="btn btn-primary" onClick={() => saveTenantSelection()}>Select Tenant</button>
                              : <button type="button" className="btn btn-primary" disabled={true}>Select Tenant</button> }
                          </div>
                        </div>
                      </div>
                    </div>

                  </div>
                </UserContext.Provider>
              </div>
          )
        } else {
          setSelectedOrganization(userInformation.organization_id);
          setSelectedTenant(userInformation.tenant_id);
          saveTenantSelection(userInformation.organization_id, userInformation.tenant_id);
        }
      }

      // Connected, authenticated and MFA'd. Tenant and Org selected. Show full interface.
      return (
          <Router>
            <ScrollToTop />
            <SessionInfoRefresh refresh={refreshSessionInfo} />
            <DarkMode enabled={darkModeEnabled} />

            <div className="nzyme d-flex">
              <AppContext.Provider value={{logout: logout, setRevision: setRevision}}>
                <UserContext.Provider value={userInformation}>
                  <TapContext.Provider value={{set: setSelectedTaps, taps: selectedTaps, selectorEnabled: tapSelectorEnabled, setSelectorEnabled: setTapSelectorEnabled}}>
                    <AlertContext.Provider value={alertInformation}>
                      <Sidebar branding={branding} />

                      <div id="main" className={"flex-fill" + (isNarrowMode() ? " narrow" : "")} >
                        <Toast />
                        <NavigationBar darkModeEnabled={darkModeEnabled}
                                       setDarkModeEnabled={setDarkModeEnabled}
                                       narrowModeEnabled={narrowModeEnabled}
                                       setNarrowModeEnabled={setNarrowModeEnabled}
                                       onLogout={onLogout} />

                        <div className="container-fluid">
                          <div className="content">
                            <Routes>
                              <Route path={ApiRoutes.DASHBOARD} element={<BriefingPage type="MAIN" />}/>

                              { /* User Profile / Own User */}
                              <Route path={ApiRoutes.USERPROFILE.PROFILE} element={<UserProfilePage onMfaReset={() => setRevision(new Date())} />}/>
                              <Route path={ApiRoutes.USERPROFILE.PASSWORD} element={<ChangeOwnPasswordPage />}/>

                              { /* Search. */}
                              <Route path={ApiRoutes.SEARCH.RESULTS} element={<SearchResultPage />}/>

                              { /* System/Authentication */ }
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.INDEX} element={<AuthenticationPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.SETTINGS} element={<AuthenticationSettingsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.SUPERADMINS.CREATE} element={<CreateSuperAdminPage/>}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.SUPERADMINS.DETAILS(':userId')} element={<SuperAdminDetailsPage/>}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.SUPERADMINS.EDIT(':userId')} element={<EditSuperAdminPage/>}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.CREATE} element={<CreateOrganizationPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.DETAILS(':organizationId')} element={<OrganizationDetailsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.TENANTS_PAGE(':organizationId')} element={<OrganizationTenantsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.ADMINS_PAGE(':organizationId')} element={<OrganizationAdministratorsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.EVENTS_PAGE(':organizationId')} element={<OrganizationEventsAndActionsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.DATABASE_PAGE(':organizationId')} element={<OrganizationDatabasePage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.QUOTAS_PAGE(':organizationId')} element={<OrganizationQuotasPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.SUBSYSTEMS_PAGE(':organizationId')} element={<OrganizationSubsystemsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.EDIT(':organizationId')} element={<EditOrganizationPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.ADMINS.CREATE(':organizationId')} element={<CreateOrganizationAdministratorPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.ADMINS.DETAILS(':organizationId', ':userId')} element={<OrganizationAdminDetailsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.ADMINS.EDIT(':organizationId', ':userId')} element={<EditOrganizationAdminPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.EVENTS.ACTIONS.CREATE(':organizationId')} element={<CreateOrganizationActionPage />} />
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.EVENTS.ACTIONS.DETAILS(':organizationId', ':actionId')} element={<OrganizationActionDetailsPage />} />
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.EVENTS.ACTIONS.EDIT(':organizationId', ':actionId')} element={<EditOrganizationActionPage />} />
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.EVENTS.SUBSCRIPTIONS.DETAILS(':organizationId', ':eventTypeName')} element={<OrganizationEventSubscriptionDetailsPage />} />
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TENANTS.DETAILS(':organizationId', ':tenantId')} element={<TenantDetailsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TENANTS.USERS_PAGE(':organizationId', ':tenantId')} element={<TenantUsersPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TENANTS.TAPS_PAGE(':organizationId', ':tenantId')} element={<TenantTapsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TENANTS.INTEGRATIONS_PAGE(':organizationId', ':tenantId')} element={<TenantIntegrationsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TENANTS.DATABASE_PAGE(':organizationId', ':tenantId')} element={<TenantDatabasePage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TENANTS.QUOTAS_PAGE(':organizationId', ':tenantId')} element={<TenantQuotasPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TENANTS.SUBSYSTEMS_PAGE(':organizationId', ':tenantId')} element={<TenantSubsystemsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TENANTS.DASHBOARDS_PAGE(':organizationId', ':tenantId')} element={<TenantDashboardsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TENANTS.MONITOR_PERFORMANCE_PAGE(':organizationId', ':tenantId')} element={<TenantMonitorPerformancePage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TENANTS.CREATE(':organizationId')} element={<CreateTenantPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TENANTS.EDIT(':organizationId', ':tenantId')} element={<EditTenantPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.USERS.CREATE(':organizationId', ':tenantId')} element={<CreateTenantUserPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.USERS.DETAILS(':organizationId', ':tenantId', ':userId')} element={<TenantUserDetailsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.USERS.EDIT(':organizationId', ':tenantId', ':userId')} element={<EditTenantUserPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TAPS.CREATE(':organizationId', ':tenantId')} element={<CreateTapPermissionPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TAPS.DETAILS(':organizationId', ':tenantId', ':tapUuid')} element={<TapPermissionDetailsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TAPS.EDIT(':organizationId', ':tenantId', ':tapUuid')} element={<EditTapPermissionsPage />}/>

                              { /* System/Taps. */}
                              <Route path={ApiRoutes.SYSTEM.TAPS.INDEX} element={<TapsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.TAPS.DETAILS(':uuid')} element={<TapDetailsPage />}/>
                              <Route path={ApiRoutes.SYSTEM.TAPS.METRICDETAILS(':uuid', ':metricType', ':metricName')} element={<TapMetricsDetailsPage />}/>

                              { /* System/Crypto. */ }
                              <Route path={ApiRoutes.SYSTEM.CRYPTO.INDEX} element={<CryptoSummaryPage />} />
                              <Route path={ApiRoutes.SYSTEM.CRYPTO.TLS.CERTIFICATE(':nodeUUID')} element={<TLSCertificateDetailsPage />} />
                              <Route path={ApiRoutes.SYSTEM.CRYPTO.TLS.WILDCARD.UPLOAD} element={<TLSWildcardCertificateUploadPage />} />
                              <Route path={ApiRoutes.SYSTEM.CRYPTO.TLS.WILDCARD.EDIT(':certificateId')} element={<TLSWildcardCertificateEditPage />} />

                              { /* System/Monitoring. */ }
                              <Route path={ApiRoutes.SYSTEM.MONITORING.INDEX} element={<MonitoringPage />} />
                              <Route path={ApiRoutes.SYSTEM.MONITORING.PROMETHEUS.INDEX} element={<PrometheusMetricsPage />} />

                              { /* System/Cluster */ }
                              <Route path={ApiRoutes.SYSTEM.CLUSTER.INDEX} element={<NodesPage />} />
                              <Route path={ApiRoutes.SYSTEM.CLUSTER.NODES.DETAILS(':uuid')} element={<NodeDetailsPage />} />
                              <Route path={ApiRoutes.SYSTEM.CLUSTER.MESSAGING.INDEX} element={<MessagingPage />} />

                              { /* System/Health */ }
                              <Route path={ApiRoutes.SYSTEM.HEALTH.INDEX} element={<HealthPage />} />

                              { /* System/Integrations */ }
                              <Route path={ApiRoutes.SYSTEM.INTEGRATIONS.INDEX} element={<IntegrationsPage />} />

                              { /* System/Events */ }
                              <Route path={ApiRoutes.SYSTEM.EVENTS.INDEX} element={<EventsPage />} />
                              <Route path={ApiRoutes.SYSTEM.EVENTS.SUBSCRIPTIONS.DETAILS(':eventTypeName')} element={<EventSubscriptionDetailsPage />} />
                              <Route path={ApiRoutes.SYSTEM.EVENTS.ACTIONS.DETAILS(':actionId')} element={<ActionDetailsPage />} />
                              <Route path={ApiRoutes.SYSTEM.EVENTS.ACTIONS.EDIT(':actionId')} element={<EditActionPage />} />
                              <Route path={ApiRoutes.SYSTEM.EVENTS.ACTIONS.CREATE} element={<CreateActionPage />} />

                              { /* System/Database */ }
                              <Route path={ApiRoutes.SYSTEM.DATABASE.INDEX} element={<DatabasePage />} />
                              <Route path={ApiRoutes.SYSTEM.DATABASE.HEALTH} element={<DatabaseHealthPage />} />
                              <Route path={ApiRoutes.SYSTEM.DATABASE.SETTINGS} element={<DatabaseSettingsPage />} />

                              { /* System/Misc. */}
                              <Route path={ApiRoutes.SYSTEM.VERSION} element={<VersionPage />}/>
                              <Route path={ApiRoutes.SYSTEM.LOOKANDFEEL} element={<LookAndFeelPage onSettingsUpdated={() => setRevision(new Date())} />} />
                              <Route path={ApiRoutes.SYSTEM.CONNECT} element={<ConnectPage />}/>
                              <Route path={ApiRoutes.SYSTEM.SUBSYSTEMS} element={<SubsystemsPage />}/>

                              { /* Locations. */ }
                              <Route path={ApiRoutes.LOCATIONS.INDEX} element={<LocationsOverviewPage />} />
                              <Route path={ApiRoutes.LOCATIONS.DETAILS(':uuid')} element={<LocationDetailsPage />} />
                              <Route path={ApiRoutes.LOCATIONS.BUILDING(':uuid')} element={<BuildingPage />} />
                              <Route element={<ProtectedRoute execute={userHasPermission(userInformation, "locations_manage")} />}>
                                <Route path={ApiRoutes.LOCATIONS.CREATE} element={<CreateLocationPage />} />
                                <Route path={ApiRoutes.LOCATIONS.EDIT(':uuid')} element={<EditLocationPage />} />
                              </Route>

                              { /* Dashboards. */ }
                              <Route element={<ProtectedRoute execute={userInformation.dashboards_enabled
                                && (userHasPermission(userInformation, "dashboards_view")
                                  || userHasPermission(userInformation, "dashboards_manage"))} />}>
                                <Route path={ApiRoutes.DASHBOARDS.INDEX} element={<DashboardsPage />} />
                                <Route path={ApiRoutes.DASHBOARDS.DETAILS(':uuid')} element={<DashboardDetailsPage />} />
                                <Route path={ApiRoutes.DASHBOARDS.VIEW(':uuid')} element={<DashboardViewPage />} />
                              </Route>
                              <Route element={<ProtectedRoute execute={userInformation.dashboards_enabled
                                && userHasPermission(userInformation, "dashboards_manage")} />}>
                                <Route path={ApiRoutes.DASHBOARDS.CREATE} element={<CreateDashboardPage />} />
                                <Route path={ApiRoutes.DASHBOARDS.EDIT(':uuid')} element={<EditDashboardPage />} />
                                <Route path={ApiRoutes.DASHBOARDS.DISPLAYS.INDEX} element={<DisplaysPage />} />
                                <Route path={ApiRoutes.DASHBOARDS.DISPLAYS.CREATE} element={<CreateDisplayPage />} />
                                <Route path={ApiRoutes.DASHBOARDS.DISPLAYS.DETAILS(':uuid')} element={<DisplayDetailsPage />} />
                                <Route path={ApiRoutes.DASHBOARDS.DISPLAYS.EDIT(':uuid')} element={<EditDisplayPage />} />
                              </Route>

                              { /* Ethernet. */ }
                              <Route element={<ProtectedRoute execute={userHasSubsystem(userInformation, "ethernet")} />}>
                                <Route path={ApiRoutes.ETHERNET.OVERVIEW} element={<BriefingPage type="ETHERNET" />}/>

                                { /* Ethernet/IP. */}
                                <Route path={ApiRoutes.ETHERNET.IP.ADDRESS_DETAILS(':addressParam')} element={<IPAddressDetailsPage />}/>

                                { /* Ethernet/L4. */}
                                <Route path={ApiRoutes.ETHERNET.L4.OVERVIEW} element={<L4OverviewPage />}/>
                                <Route path={ApiRoutes.ETHERNET.L4.SESSIONS} element={<L4SessionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.L4.SETTINGS} element={<L4SettingsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.L4.TCP.SESSION_DETAILS(':sessionKey', ':startTime')} element={<TCPSessionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.L4.UDP.SESSION_DETAILS(':sessionKey', ':startTime')} element={<UDPSessionDetailsPage />}/>

                                { /* Ethernet/Topology. */}
                                <Route path={ApiRoutes.ETHERNET.TOPOLOGY.INDEX} element={<TopologyPage />}/>

                                { /* Ethernet/Segmentation. */}
                                <Route path={ApiRoutes.ETHERNET.SEGMENTATION.INDEX} element={<SegmentationOverviewPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SEGMENTATION.SEGMENTS.INDEX} element={<SegmentsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SEGMENTATION.SEGMENTS.CREATE} element={<CreateSegmentPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SEGMENTATION.SEGMENTS.DETAILS(':uuid')} element={<SegmentDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SEGMENTATION.SEGMENTS.EDIT(':uuid')} element={<EditSegmentPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SEGMENTATION.POLICIES.INDEX} element={<SegmentationPoliciesPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SEGMENTATION.POLICIES.CREATE} element={<CreateSegmentationPolicyPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SEGMENTATION.POLICIES.DETAILS(':uuid')} element={<SegmentationPolicyDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SEGMENTATION.POLICIES.EDIT(':uuid')} element={<EditSegmentationPolicyPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SEGMENTATION.FINDINGS.INDEX} element={<SegmentationFindingsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SEGMENTATION.FINDINGS.DETAILS(':uuid')} element={<SegmentationFindingDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SEGMENTATION.SETTINGS} element={<SegmentationSettingsPage />}/>

                                { /* Ethernet/Assets. */}
                                <Route path={ApiRoutes.ETHERNET.ASSETS.INDEX} element={<EthernetAssetsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.DETAILS(`:uuid`)} element={<AssetDetailsPage />} />
                                <Route path={ApiRoutes.ETHERNET.ASSETS.EXPORT(`:uuid`)} element={<AssetExportPage />} />
                                <Route path={ApiRoutes.ETHERNET.ASSETS.DHCP.INDEX} element={<DHCPTransactionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.DHCP.TRANSACTION_DETAILS(':transactionId')} element={<DHCPTransactionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.DHCP.EXCLUSIONS.INDEX} element={<DHCPFingerprintExclusionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.DHCP.EXCLUSIONS.CREATE} element={<CreateDHCPFingerprintExclusionPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.DHCP.EXCLUSIONS.DETAILS(':uuid')} element={<DHCPFingerprintExclusionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.DHCP.EXCLUSIONS.EDIT(':uuid')} element={<EditDHCPFingerprintExclusionPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.ARP.INDEX} element={<ARPPacketsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.NDP.INDEX} element={<NDPMessagesPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.NDP.ROUTER_ADVERTISEMENTS} element={<NDPRouterAdvertisementsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.IDENTITY.DUPLICATES} element={<AssetIdentityPage key="duplicates" tab="duplicates" />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.IDENTITY.CHANGES} element={<AssetIdentityPage key="changes" tab="changes" />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.IDENTITY.LINKS} element={<AssetIdentityPage key="links" tab="links" />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.IDENTITY.DUPLICATE_DETAILS(':uuid')} element={<DuplicateMacFindingDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.IDENTITY.CHANGE_DETAILS(':uuid')} element={<IdentityChangeFindingDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.IDENTITY.LINK_DETAILS(':uuid')} element={<AssetLinkDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.IDENTITY.EXCLUSIONS.INDEX} element={<AssetIdentityExclusionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.IDENTITY.EXCLUSIONS.CREATE} element={<CreateAssetIdentityExclusionPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.IDENTITY.EXCLUSIONS.DETAILS(':uuid')} element={<AssetIdentityExclusionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.IDENTITY.EXCLUSIONS.EDIT(':uuid')} element={<EditAssetIdentityExclusionPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.DEFINITIONS} element={<DeviceDefinitionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.DEFINITION_DETAILS(':id')} element={<DeviceDefinitionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.VAMPIRES} element={<VampiresPage />}/>
                                <Route path={ApiRoutes.ETHERNET.VAMPIRES.INDEX} element={<VampiresOnNetworkPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.INDEX} element={<DeviceRecognitionExclusionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.CREATE} element={<CreateDeviceRecognitionExclusionPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.DETAILS(':uuid')} element={<DeviceRecognitionExclusionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.EDIT(':uuid')} element={<EditDeviceRecognitionExclusionPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.TAGS.INDEX} element={<AssetTagsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.TAGS.CREATE} element={<CreateAssetTagPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.TAGS.EDIT(':uuid')} element={<EditAssetTagPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ASSETS.SETTINGS} element={<EthernetAssetsSettingsPage />}/>

                                { /* Ethernet/DNS. */}
                                <Route path={ApiRoutes.ETHERNET.DNS.INDEX} element={<DNSOverviewPage />}/>
                                <Route path={ApiRoutes.ETHERNET.DNS.TRANSACTION_LOGS} element={<DNSTransactionLogsPage />}/>

                                { /* Ethernet/Remote. */}
                                <Route path={ApiRoutes.ETHERNET.REMOTE.SSH.INDEX} element={<SSHSessionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.REMOTE.SSH.SESSION_DETAILS(':sessionId')} element={<SSHSessionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.REMOTE.VNC.INDEX} element={<VNCSessionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.REMOTE.SNMP.INDEX} element={<SNMPPage />}/>
                                <Route path={ApiRoutes.ETHERNET.REMOTE.SNMP.PAIR_DETAILS(':pairKey')} element={<SNMPPairDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.REMOTE.VNC.SESSION_DETAILS(':sessionId')} element={<VNCSessionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.REMOTE.RDP.INDEX} element={<RDPSessionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.REMOTE.RDP.SESSION_DETAILS(':sessionId')} element={<RDPSessionDetailsPage />}/>
                                {REMOTE_ACCESS_PROTOCOLS.map((protocol) => (
                                    <React.Fragment key={protocol.id}>
                                      <Route path={ApiRoutes.ETHERNET.REMOTE.PROTOCOL.INDEX(protocol.id)} element={<RemoteAccessSessionsPage protocol={protocol} key={protocol.id} />}/>
                                      <Route path={ApiRoutes.ETHERNET.REMOTE.PROTOCOL.SESSION_DETAILS(protocol.id, ':sessionId')} element={<RemoteAccessSessionDetailsPage protocol={protocol} key={protocol.id} />}/>
                                    </React.Fragment>
                                ))}

                                { /* Ethernet/TLS. */}
                                <Route path={ApiRoutes.ETHERNET.TLS.SESSIONS.INDEX} element={<TLSSessionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.TLS.SESSIONS.DETAILS(':sessionKey')} element={<TLSSessionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.TLS.CERTIFICATES.INDEX} element={<TLSCertificatesPage />}/>
                                <Route path={ApiRoutes.ETHERNET.TLS.CERTIFICATES.DETAILS(':sha256')} element={<EthernetTLSCertificateDetailsPage />}/>

                                { /* Ethernet/Tunnels. */}
                                <Route path={ApiRoutes.ETHERNET.TUNNELS.SOCKS.INDEX} element={<SOCKSTunnelsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.TUNNELS.SOCKS.TUNNEL_DETAILS(':sessionId')} element={<SOCKSTunnelDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.TUNNELS.VPN.INDEX} element={<VPNTunnelsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.TUNNELS.VPN.TUNNEL_DETAILS(':sessionId')} element={<VPNTunnelDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.TUNNELS.VPN.SETTINGS} element={<VPNSettingsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.TUNNELS.IPV6_TRANSITION.INDEX} element={<Ipv6TransitionTunnelsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.TUNNELS.IPV6_TRANSITION.TUNNEL_DETAILS(':sessionId')} element={<Ipv6TransitionTunnelDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.DNS.TUNNELS.INDEX} element={<DnsTunnelsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.DNS.TUNNELS.DETAILS(':uuid')} element={<DnsTunnelFindingDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.DNS.TUNNELS.SETTINGS} element={<DnsTunnelSettingsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.DNS.TUNNELS.EXCLUSIONS.INDEX} element={<DnsTunnelExclusionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.DNS.TUNNELS.EXCLUSIONS.CREATE} element={<CreateDnsTunnelExclusionPage />}/>
                                <Route path={ApiRoutes.ETHERNET.DNS.TUNNELS.EXCLUSIONS.DETAILS(':uuid')} element={<DnsTunnelExclusionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.DNS.TUNNELS.EXCLUSIONS.EDIT(':uuid')} element={<EditDnsTunnelExclusionPage />}/>

                                { /* Ethernet/Streams. */}
                                <Route path={ApiRoutes.ETHERNET.STREAMS.WEBRTC.INDEX} element={<WebRTCSessionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.STREAMS.WEBRTC.DETAILS(':negotiationKey')} element={<WebRTCSessionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.STREAMS.RTSP.INDEX} element={<RTSPStreamsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.STREAMS.RTSP.DETAILS(':sessionKey')} element={<RTSPStreamDetailsPage />}/>

                                { /* Ethernet/Time. */}
                                <Route path={ApiRoutes.ETHERNET.TIME.NTP.INDEX} element={<NTPOverviewPage />}/>
                                <Route path={ApiRoutes.ETHERNET.TIME.NTP.TRANSACTION_DETAILS(':transactionId')} element={<NTPTransactionDetailsPage />}/>

                                { /* Ethernet/NAT. */}
                                <Route path={ApiRoutes.ETHERNET.NAT.TRAVERSAL.STUN_CONNECTIONS.INDEX} element={<STUNConnectionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.NAT.TRAVERSAL.STUN_CONNECTIONS.DETAILS(':negotiationKey')} element={<STUNConnectionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.NAT.TRAVERSAL.STUN_DISCOVERY.INDEX} element={<STUNDiscoveriesPage />}/>

                                { /* Ethernet/Beacons. */}
                                <Route path={ApiRoutes.ETHERNET.BEACONS.INDEX} element={<BeaconsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.BEACONS.DETAILS(':uuid')} element={<BeaconDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.BEACONS.SETTINGS} element={<BeaconsSettingsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.BEACONS.EXCLUSIONS.INDEX} element={<BeaconExclusionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.BEACONS.EXCLUSIONS.CREATE} element={<CreateBeaconExclusionPage />}/>
                                <Route path={ApiRoutes.ETHERNET.BEACONS.EXCLUSIONS.DETAILS(':uuid')} element={<BeaconExclusionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.BEACONS.EXCLUSIONS.EDIT(':uuid')} element={<EditBeaconExclusionPage />}/>

                                { /* Ethernet/Recon. */}
                                <Route path={ApiRoutes.ETHERNET.RECON.SCANS.INDEX} element={<ReconScansPage />}/>
                                <Route path={ApiRoutes.ETHERNET.RECON.SCANS.DETAILS(':uuid')} element={<ReconScanDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.RECON.SCANS.SETTINGS} element={<ReconSettingsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.RECON.SCANS.EXCLUSIONS.INDEX} element={<ReconExclusionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.RECON.SCANS.EXCLUSIONS.CREATE} element={<CreateReconExclusionPage />}/>
                                <Route path={ApiRoutes.ETHERNET.RECON.SCANS.EXCLUSIONS.DETAILS(':uuid')} element={<ReconExclusionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.RECON.SCANS.EXCLUSIONS.EDIT(':uuid')} element={<EditReconExclusionPage />}/>
                                <Route path={ApiRoutes.ETHERNET.RECON.FINGERPRINTING.INDEX} element={<ReconFingerprintingPage />}/>
                                <Route path={ApiRoutes.ETHERNET.RECON.FINGERPRINTING.DETAILS(':uuid')} element={<ReconScanDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.RECON.HOSTS.INDEX} element={<ReconProbedHostsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.RECON.HOSTS.DETAILS(':address')} element={<ReconProbedHostDetailsPage />}/>

                                { /* Ethernet/Spoofing. */}
                                <Route path={ApiRoutes.ETHERNET.SPOOFING.ARP.INDEX} element={<ArpSpoofingPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SPOOFING.ARP.DETAILS(':uuid')} element={<ArpSpoofingFindingDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SPOOFING.DHCP.INDEX} element={<DhcpSpoofingPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SPOOFING.DHCP.DETAILS(':uuid')} element={<DhcpSpoofingFindingDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SPOOFING.NAME_RESOLUTION.INDEX} element={<NameResolutionSpoofingPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SPOOFING.NAME_RESOLUTION.DETAILS(':uuid')} element={<NameResolutionSpoofingFindingDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SPOOFING.DNS.INDEX} element={<DnsSpoofingPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SPOOFING.DNS.DETAILS(':uuid')} element={<DnsSpoofingFindingDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SPOOFING.SETTINGS} element={<SpoofingSettingsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SPOOFING.EXCLUSIONS.INDEX} element={<SpoofingExclusionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SPOOFING.EXCLUSIONS.CREATE} element={<CreateSpoofingExclusionPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SPOOFING.EXCLUSIONS.DETAILS(':uuid')} element={<SpoofingExclusionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.SPOOFING.EXCLUSIONS.EDIT(':uuid')} element={<EditSpoofingExclusionPage />}/>

                                { /* Ethernet/ICMP. */}
                                <Route path={ApiRoutes.ETHERNET.ICMP.OVERVIEW} element={<IcmpTrafficPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ICMP.REDIRECTS.INDEX} element={<IcmpRedirectsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ICMP.TRACEROUTES.INDEX} element={<IcmpTraceroutesPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ICMP.UNREACHABLES} element={<IcmpUnreachablesPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ICMP.UNREACHABLE_HOSTS} element={<IcmpUnreachableHostsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ICMP.TUNNELS.INDEX} element={<IcmpTunnelsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ICMP.REDIRECTS.DETAILS(':uuid')} element={<IcmpRedirectDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ICMP.TRACEROUTES.DETAILS(':uuid')} element={<IcmpTracerouteDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ICMP.TUNNELS.DETAILS(':uuid')} element={<IcmpTunnelDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ICMP.EXCLUSIONS.INDEX} element={<IcmpExclusionsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ICMP.EXCLUSIONS.CREATE} element={<CreateIcmpExclusionPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ICMP.EXCLUSIONS.DETAILS(':uuid')} element={<IcmpExclusionDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ICMP.EXCLUSIONS.EDIT(':uuid')} element={<EditIcmpExclusionPage />}/>
                                <Route path={ApiRoutes.ETHERNET.ICMP.SETTINGS} element={<IcmpSettingsPage />}/>

                                { /* Ethernet/Portal Integrity */ }
                                <Route path={ApiRoutes.ETHERNET.PORTAL_INTEGRITY.INDEX} element={<PortalIntegrityPage />}/>
                                <Route path={ApiRoutes.ETHERNET.PORTAL_INTEGRITY.REPORT_DETAILS(':uuid')} element={<PortalIntegrityReportDetailsPage />}/>
                                <Route path={ApiRoutes.ETHERNET.PORTAL_INTEGRITY.CONTROL_URL_DETAILS(':uuid')} element={<PortalIntegrityControlUrlDetailsPage />}/>

                                { /* Ethernet Monitoring. */}
                                <Route path={ApiRoutes.ETHERNET.MONITORING.MONITORS.INDEX} element={<EthernetMonitorsPage />}/>
                              </Route>

                              { /* 802.11. */ }
                              <Route element={<ProtectedRoute execute={userHasSubsystem(userInformation, "dot11")} />}>
                                { /* 802.11/Monitoring. */ }
                                <Route element={<ProtectedRoute execute={userHasPermission(userInformation, "dot11_monitoring_manage")} />}>
                                  <Route path={ApiRoutes.DOT11.MONITORING.INDEX} element={<Dot11MonitoringPage />} />
                                  <Route path={ApiRoutes.DOT11.MONITORING.CREATE} element={<CreateMonitoredNetworkPage />} />
                                  <Route path={ApiRoutes.DOT11.MONITORING.SSID_DETAILS(':uuid')} element={<MonitoredNetworkDetailsPage/>} />
                                  <Route path={ApiRoutes.DOT11.MONITORING.CONFIGURATION_IMPORT(':uuid')} element={<MonitoredNetworkConfigurationImportPage/>} />
                                  <Route path={ApiRoutes.DOT11.MONITORING.DISCO.CONFIGURATION(':uuid')} element={<ConfigureDiscoDetectionMethodPage />} />
                                  <Route path={ApiRoutes.DOT11.MONITORING.SIMILAR_SSID_CONFIGURATION(':uuid')} element={<SimilarSSIDConfigurationPage />} />
                                  <Route path={ApiRoutes.DOT11.MONITORING.CHANNEL_SWITCH_CONFIGURATION(':uuid')} element={<ChannelSwitchConfigurationPage />} />
                                  <Route path={ApiRoutes.DOT11.MONITORING.SIGNAL_TRACK_CONFIGURATION(':uuid')} element={<SignalTrackConfigurationPage />} />
                                  <Route path={ApiRoutes.DOT11.MONITORING.RESTRICTED_SUBSTRINGS_CONFIGURATION(':uuid')} element={<RestrictedSubstringsConfigurationPage />} />
                                  <Route path={ApiRoutes.DOT11.MONITORING.CLIENTS_CONFIGURATION(':uuid')} element={<MonitoredClientsConfigurationPage />} />
                                  <Route path={ApiRoutes.DOT11.MONITORING.PROBE_REQUESTS.INDEX} element={<ProbeRequestsPage />}/>
                                  <Route path={ApiRoutes.DOT11.MONITORING.PROBE_REQUESTS.CREATE} element={<CreateProbeRequestPage />}/>
                                  <Route path={ApiRoutes.DOT11.MONITORING.PROBE_REQUESTS.EDIT(':id')} element={<EditProbeRequestPage />}/>
                                  <Route path={ApiRoutes.DOT11.MONITORING.SSIDS.INDEX} element={<SSIDMonitoringPage />}/>
                                </Route>
                                <Route path={ApiRoutes.DOT11.MONITORING.MONITORS.INDEX} element={<Dot11MonitorsPage />}/>

                                { /* 802.11/Bandits. */ }
                                <Route path={ApiRoutes.DOT11.BANDITS.INDEX} element={<BanditsPage />} />
                                <Route path={ApiRoutes.DOT11.BANDITS.DETECTION_DETAILS(':uuid')} element={<BanditDetectionDetailsPage />} />
                                <Route path={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.INDEX} element={<BanditExclusionsPage />} />
                                <Route path={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.DETAILS(':uuid')} element={<BanditExclusionDetailsPage />} />
                                <Route element={<ProtectedRoute execute={userHasPermission(userInformation, "dot11_monitoring_manage")} />}>
                                  <Route path={ApiRoutes.DOT11.BANDITS.DEFINITIONS} element={<BanditDefinitionsPage />} />
                                  <Route path="/dot11/bandits/definitions/connect/show/:id" element={<ConnectBanditDetailsPage />} />
                                  <Route path={ApiRoutes.DOT11.BANDITS.CREATE} element={<CreateCustomBanditPage />} />
                                  <Route path={ApiRoutes.DOT11.BANDITS.CUSTOM_DETAILS(':id')} element={<CustomBanditDetailsPage />} />
                                  <Route path={ApiRoutes.DOT11.BANDITS.EDIT(':id')} element={<EditCustomBanditPage />} />
                                  <Route path={ApiRoutes.DOT11.BANDITS.SETTINGS} element={<BanditsSettingsPage />} />
                                  <Route path={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.CREATE} element={<CreateBanditExclusionPage />} />
                                  <Route path={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.EDIT(':uuid')} element={<EditBanditExclusionPage />} />
                                </Route>

                                { /* 802.11/Networks. */}
                                <Route path={ApiRoutes.DOT11.OVERVIEW} element={<BriefingPage type="DOT11" />}/>
                                <Route path={ApiRoutes.DOT11.NETWORKS.BSSIDS.INDEX} element={<BSSIDsPage />}/>
                                <Route path={ApiRoutes.DOT11.NETWORKS.BSSIDS.DETAILS(':bssidParam')} element={<BSSIDDetailsPage />}/>
                                <Route path={ApiRoutes.DOT11.NETWORKS.BSSIDS.TIMELIME(':bssidParam')} element={<BSSIDTimelinePage />}/>
                                <Route path={ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.INDEX} element={<AdvertisementAnomaliesPage />}/>
                                <Route path={ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.DETAILS(':uuid')} element={<AdvertisementAnomalyDetailsPage />}/>
                                <Route path={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.INDEX} element={<WifiDeviceDefinitionsPage />}/>
                                <Route path="/dot11/bssids/devicedefinitions/show/:id" element={<WifiDeviceDefinitionDetailsPage />}/>
                                <Route element={<ProtectedRoute execute={userHasPermission(userInformation, "dot11_monitoring_manage")} />}>
                                  <Route path={ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS} element={<BSSIDsSettingsPage />}/>
                                  <Route path={ApiRoutes.DOT11.NETWORKS.BSSIDS.EXCLUSIONS.CREATE} element={<CreateAdvertisementExclusionPage />}/>
                                  <Route path={ApiRoutes.DOT11.NETWORKS.BSSIDS.EXCLUSIONS.EDIT(':uuid')} element={<EditAdvertisementExclusionPage />}/>
                                  <Route path={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.EXCLUSIONS.CREATE} element={<CreateDeviceExclusionPage />}/>
                                  <Route path={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.EXCLUSIONS.EDIT(':uuid')} element={<EditDeviceExclusionPage />}/>
                                </Route>
                                <Route path={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.EXCLUSIONS.DETAILS(':uuid')} element={<DeviceExclusionDetailsPage />}/>
                                <Route path={ApiRoutes.DOT11.NETWORKS.BSSIDS.EXCLUSIONS.DETAILS(':uuid')} element={<AdvertisementExclusionDetailsPage />}/>
                                <Route path={ApiRoutes.DOT11.NETWORKS.SSIDS.DETAILS(':bssidParam', ':ssidParam', ':frequencyParam')} element={<SSIDDetailsPage />} />
                                <Route path={ApiRoutes.DOT11.NETWORKS.SSIDS.TIMELINE(':bssidParam', ':ssidParam', ':frequencyParam')} element={<SSIDTimelinePage />} />

                                { /* 802.11/Clients. */}
                                <Route path={ApiRoutes.DOT11.CLIENTS.CONNECTED} element={<ClientsPage />}/>
                                <Route path={ApiRoutes.DOT11.CLIENTS.DISCONNECTED} element={<DisconnectedClientsPage />}/>
                                <Route path={ApiRoutes.DOT11.CLIENTS.DETAILS(':macParam')} element={<ClientDetailsPage />}/>

                                { /* 802.11/Disco. */}
                                <Route path={ApiRoutes.DOT11.DISCO.INDEX} element={<DiscoPage />}/>
                                <Route path={ApiRoutes.DOT11.DISCO.ANOMALIES.INDEX} element={<DiscoAnomaliesPage />}/>
                                <Route path={ApiRoutes.DOT11.DISCO.ANOMALIES.DETAILS(':uuid')} element={<DiscoAnomalyDetailsPage />}/>
                                <Route path={ApiRoutes.DOT11.DISCO.SIGNAL} element={<DiscoSignalPage />}/>
                                <Route element={<ProtectedRoute execute={userHasPermission(userInformation, "dot11_monitoring_manage")} />}>
                                  <Route path={ApiRoutes.DOT11.DISCO.SETTINGS} element={<DiscoSettingsPage />}/>
                                </Route>

                                { /* 802.11/Channel Switches. */}
                                <Route path={ApiRoutes.DOT11.CHANNEL_SWITCHES.INDEX} element={<ChannelSwitchesPage />}/>
                                <Route path={ApiRoutes.DOT11.CHANNEL_SWITCHES.ANOMALIES.INDEX} element={<ChannelSwitchAnomaliesPage />}/>
                                <Route path={ApiRoutes.DOT11.CHANNEL_SWITCHES.ANOMALIES.DETAILS(':id')} element={<ChannelSwitchAnomalyDetailsPage />}/>
                                <Route path={ApiRoutes.DOT11.CHANNEL_SWITCHES.SIGNAL} element={<ChannelSwitchSignalPage />}/>
                                <Route element={<ProtectedRoute execute={userHasPermission(userInformation, "dot11_monitoring_manage")} />}>
                                  <Route path={ApiRoutes.DOT11.CHANNEL_SWITCHES.SETTINGS} element={<ChannelSwitchSettingsPage />}/>
                                </Route>
                              </Route>

                              { /* Bluetooth. */ }
                              <Route element={<ProtectedRoute execute={userHasSubsystem(userInformation, "bluetooth")} />}>
                                <Route path={ApiRoutes.BLUETOOTH.OVERVIEW} element={<BriefingPage type="BLUETOOTH" />}/>

                                { /* Bluetooth Clients/Devices. */}
                                <Route path={ApiRoutes.BLUETOOTH.DEVICES.INDEX} element={<BluetoothDevicesPage />}/>
                                <Route path={ApiRoutes.BLUETOOTH.DEVICES.DETAILS(':macParam')} element={<BluetoothDeviceDetailsPage />}/>

                                { /* Bluetooth Monitoring. */}
                                <Route path={ApiRoutes.BLUETOOTH.MONITORING.MONITORS.INDEX} element={<BluetoothMonitorsPage />}/>
                              </Route>

                              { /* UAV. */ }
                              <Route element={<ProtectedRoute execute={userHasSubsystem(userInformation, "uav")} />}>
                                <Route path={ApiRoutes.UAV.INDEX} element={<UavsPage />}/>
                                <Route path={ApiRoutes.UAV.DETAILS(':identifierParam')} element={<UavDetailsPage />}/>
                                <Route path={ApiRoutes.UAV.TYPES.INDEX} element={<UavTypesPage />}/>
                                <Route path={ApiRoutes.UAV.TYPES.CREATE} element={<CreateCustomTypePage />}/>
                                <Route path={ApiRoutes.UAV.TYPES.EDIT(':uuid')} element={<EditCustomTypePage />}/>

                                <Route path={ApiRoutes.UAV.MONITORING.INDEX} element={<UavMonitoringPage />}/>
                              </Route>

                              { /* Context. */ }
                              <Route path={ApiRoutes.CONTEXT.MAC_ADDRESSES.INDEX} element={<MacAddressContextPage />}/>
                              <Route path={ApiRoutes.CONTEXT.MAC_ADDRESSES.CREATE} element={<CreateMacAddressContextPage />}/>
                              <Route path={ApiRoutes.CONTEXT.MAC_ADDRESSES.SHOW(':uuid')} element={<MacAddressContextDetailsPage />}/>
                              <Route path={ApiRoutes.CONTEXT.MAC_ADDRESSES.EDIT(':uuid')} element={<EditMacAddressContextPage />}/>
                              <Route path={ApiRoutes.CONTEXT.NETWORKS.INDEX} element={<NetworksContextPage />}/>
                              <Route path={ApiRoutes.CONTEXT.NETWORKS.CREATE} element={<CreateNetworkContextPage />}/>
                              <Route path={ApiRoutes.CONTEXT.NETWORKS.SHOW(':uuid')} element={<NetworkContextDetailsPage />}/>
                              <Route path={ApiRoutes.CONTEXT.NETWORKS.EDIT(':uuid')} element={<EditNetworkContextPage />}/>

                              { /* Alerts. */}
                              <Route path={ApiRoutes.ALERTS.INDEX} element={<AlertsPage />}/>
                              <Route path={ApiRoutes.ALERTS.DETAILS(':uuid')} element={<AlertDetailsPage />}/>
                              <Route path={ApiRoutes.ALERTS.SUBSCRIPTIONS.INDEX} element={<AlertSubscriptionsPage />}/>
                              <Route path={ApiRoutes.ALERTS.SUBSCRIPTIONS.DETAILS(':detectionName')} element={<AlertSubscriptionDetailsPage />}/>

                              { /* Monitors. */}
                              <Route path={ApiRoutes.ALERTS.MONITORS.DETAILS(':id')} element={<MonitorDetailsPage />}/>
                              <Route path={ApiRoutes.ALERTS.MONITORS.EDIT(':id')} element={<EditMonitorPage />}/>
                              <Route path="/alerts/monitors/connect/show/:id" element={<ConnectMonitorDefinitionPage />}/>
                              <Route path={ApiRoutes.ALERTS.MONITORS.EXCLUSIONS.CREATE(':id')} element={<CreateMonitorExclusionPage />}/>
                              <Route path={ApiRoutes.ALERTS.MONITORS.EXCLUSIONS.DETAILS(':id', ':uuid')} element={<MonitorExclusionDetailsPage />}/>
                              <Route path={ApiRoutes.ALERTS.MONITORS.EXCLUSIONS.EDIT(':id', ':uuid')} element={<EditMonitorExclusionPage />}/>

                              { /* 404. */}
                              <Route path={ApiRoutes.NOT_FOUND} element={<NotFoundPage />}/>

                              { /* Catch-all. */}
                              <Route path="*" element={<NotFoundPage />}/>
                            </Routes>

                            <Footer />
                          </div>
                        </div>
                      </div>
                    </AlertContext.Provider>
                  </TapContext.Provider>
                </UserContext.Provider>
              </AppContext.Provider>
            </div>
          </Router>
      )
    }
  }

}

export default App
