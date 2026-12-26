import React from "react";
import GenericAlertDetails from "./GenericAlertDetails";
import MonitorChannelAlertDetails from "./dot11/MonitorChannelAlertDetails";
import MonitorBSSIDAlertDetails from "./dot11/MonitorBSSIDAlertDetails";
import MonitorFingerprintAlertDetails from "./dot11/MonitorFingerprintAlertDetails";
import MonitorSecuritySuiteAlertDetails from "./dot11/MonitorSecuritySuiteAlertDetails";
import MonitorSignalTrackAlertDetails from "./dot11/MonitorSignalTrackAlertDetails";
import BanditContactAlertDetails from "./dot11/BanditContactAlertDetails";
import BanditContactPwnagotchiAlertDetails from "./dot11/BanditContactPwnagotchiAlertDetails";
import MonitorDiscoAnomalyAlertDetails from "./dot11/MonitorDiscoAnomalyAlertDetails";
import MonitorChannelSwitchAnomalyAlertDetails from "./dot11/MonitorChannelSwitchAnomalyAlertDetails";
import MonitorMultipleChannelsAlertDetails from "./dot11/MonitorMultipleChannelsAlertDetails";
import MonitorCountryAlertDetails from "./dot11/MonitorCountryAlertDetails";
import AdvertisementAnomalyAlertDetails from "./dot11/AdvertisementAnomalyAlertDetails";
import SimilarLookingSSIDAlertDetails from "./dot11/SimilarLookingSSIDAlertDetails";
import RestrictedSSIDSubstringAlertDetails from "./dot11/RestrictedSSIDSubstringAlertDetails";
import MonitoredProbeRequestAlertDetails from "./dot11/MonitoredProbeRequestAlertDetails";
import UnapprovedSSIDAlertDetails from "./dot11/UnapprovedSSIDAlertDetails";
import UnapprovedHiddenAccessPointAlertDetails from "./dot11/UnapprovedHiddenAccessPointAlertDetails";
import UnapprovedClientAlertDetails from "./dot11/UnapprovedClientAlertDetails";
import UavDetectedAlertDetails from "./uav/UavDetectedAlertDetails";
import MonitorTriggeredAlertDetails from "./generic/MonitorTriggeredAlertDetails";
import EnvironmentalSevereAlertDetails from "./generic/EnvironmentalSevereAlertDetails";
import BeaconAlertDetails from "./ethernet/BeaconAlertDetails";
import ReconScanAlertDetails from "./ethernet/ReconScanAlertDetails";
import ArpSpoofingAlertDetails from "./ethernet/ArpSpoofingAlertDetails";
import DhcpSpoofingAlertDetails from "./ethernet/DhcpSpoofingAlertDetails";
import NameResolutionSpoofingAlertDetails from "./ethernet/NameResolutionSpoofingAlertDetails";
import DnsSpoofingAlertDetails from "./ethernet/DnsSpoofingAlertDetails";
import DnsTunnelAlertDetails from "./ethernet/DnsTunnelAlertDetails";
import PortalIntegrityAlertDetails from "./ethernet/PortalIntegrityAlertDetails";
import IcmpAlertDetails from "./ethernet/IcmpAlertDetails";
import AssetNewAlertDetails from "./ethernet/AssetNewAlertDetails";
import AssetDhcpFingerprintAlertDetails from "./ethernet/AssetDhcpFingerprintAlertDetails";
import AssetIdentityAlertDetails from "./ethernet/AssetIdentityAlertDetails";
import AssetVampireAlertDetails from "./ethernet/AssetVampireAlertDetails";
import SegmentationPolicyAlertDetails from "./ethernet/SegmentationPolicyAlertDetails";

function AlertDetails(props) {

  const alert = props.alert;

  switch (alert.detection_type) {
    case "MONITOR_TRIGGERED_ETHERNET":
    case "MONITOR_TRIGGERED_DOT11":
    case "MONITOR_TRIGGERED_BLUETOOTH":
      return <MonitorTriggeredAlertDetails alert={alert} />
    case "DOT11_MONITOR_BSSID":
      return <MonitorBSSIDAlertDetails alert={alert} />
    case "DOT11_MONITOR_CHANNEL":
      return <MonitorChannelAlertDetails alert={alert} />
    case "DOT11_MONITOR_FINGERPRINT":
      return <MonitorFingerprintAlertDetails alert={alert} />
    case "DOT11_MONITOR_SECURITY_SUITE":
      return <MonitorSecuritySuiteAlertDetails alert={alert} />
    case "DOT11_MONITOR_SIGNAL_TRACK":
      return <MonitorSignalTrackAlertDetails alert={alert} />
    case "DOT11_MONITOR_DISCO_ANOMALIES":
      return <MonitorDiscoAnomalyAlertDetails alert={alert} />
    case "DOT11_MONITOR_CHANNEL_SWITCH_ANOMALIES":
      return <MonitorChannelSwitchAnomalyAlertDetails alert={alert} />
    case "DOT11_CHANNEL_SWITCH_ANOMALIES":
      return <MonitorChannelSwitchAnomalyAlertDetails alert={alert} monitored={false} />
    case "DOT11_MONITOR_MULTIPLE_CHANNELS":
      return <MonitorMultipleChannelsAlertDetails alert={alert} />
    case "DOT11_MONITOR_COUNTRY":
      return <MonitorCountryAlertDetails alert={alert} />
    case "DOT11_ADVERTISEMENT_ANOMALIES":
      return <AdvertisementAnomalyAlertDetails alert={alert} />
    case "DOT11_BANDIT_CONTACT":
      if (!alert.attributes.bandit_source && alert.attributes.bandit_name === "Pwnagotchi") {
        return <BanditContactPwnagotchiAlertDetails alert={alert} />
      } else {
        return <BanditContactAlertDetails alert={alert} />
      }
    case "DOT11_MONITOR_SIMILAR_LOOKING_SSID":
      return <SimilarLookingSSIDAlertDetails alert={alert} />
    case "DOT11_MONITOR_SSID_SUBSTRING":
      return <RestrictedSSIDSubstringAlertDetails alert={alert} />
    case "DOT11_PROBEREQ":
      return <MonitoredProbeRequestAlertDetails alert={alert} />
    case "DOT11_UNAPPROVED_SSID":
      return <UnapprovedSSIDAlertDetails alert={alert} />
    case "DOT11_UNAPPROVED_HIDDEN_ACCESS_POINT":
      return <UnapprovedHiddenAccessPointAlertDetails alert={alert} />
    case "DOT11_UNAPPROVED_CLIENT":
      return <UnapprovedClientAlertDetails alert={alert} />
    case "UAV_DETECTED_CLASSIFICATION_UNKNOWN":
    case "UAV_DETECTED_CLASSIFICATION_FRIENDLY":
    case "UAV_DETECTED_CLASSIFICATION_NEUTRAL":
    case "UAV_DETECTED_CLASSIFICATION_HOSTILE":
      return <UavDetectedAlertDetails alert={alert} />
    case "ENVIRONMENTAL_SEVERE_ALERT":
      return <EnvironmentalSevereAlertDetails alert={alert} />
    case "BEACON_NEW":
    case "BEACON_NEW_SOURCE":
    case "BEACON_ACTIVITY_SUSPICIOUS":
    case "BEACON_ACTIVITY_MALICIOUS":
      return <BeaconAlertDetails alert={alert} />
    case "RECON_SCAN_NEW":
    case "RECON_FINGERPRINTING_NEW":
      return <ReconScanAlertDetails alert={alert} />
    case "SPOOFING_ARP_NEW":
    case "SPOOFING_NDP_NEW":
      return <ArpSpoofingAlertDetails alert={alert} />
    case "SPOOFING_DHCP_ROGUE_SERVER":
    case "SPOOFING_DHCP_PARAMETERS_CHANGED":
    case "SPOOFING_RA_ROGUE_ROUTER":
    case "SPOOFING_RA_PARAMETERS_CHANGED":
      return <DhcpSpoofingAlertDetails alert={alert} />
    case "SPOOFING_NAME_RESOLUTION_POISONING":
      return <NameResolutionSpoofingAlertDetails alert={alert} />
    case "SPOOFING_DNS_NEW":
      return <DnsSpoofingAlertDetails alert={alert} />
    case "DNS_TUNNEL":
      return <DnsTunnelAlertDetails alert={alert} />
    case "ICMP_REDIRECT":
    case "ICMP_TRACEROUTE":
    case "ICMP_TUNNEL":
      return <IcmpAlertDetails alert={alert} />
    case "PORTAL_INTEGRITY_PORTAL_MISSING":
    case "PORTAL_INTEGRITY_PORTAL_UNEXPECTED":
    case "PORTAL_INTEGRITY_PORTAL_WRONG":
    case "PORTAL_INTEGRITY_REQUEST_FAILED":
    case "PORTAL_INTEGRITY_PROBE_SILENT":
      return <PortalIntegrityAlertDetails alert={alert} />
    case "ASSETS_NEW":
      return <AssetNewAlertDetails alert={alert} />
    case "ASSETS_DHCP_FINGERPRINT_NEW":
      return <AssetDhcpFingerprintAlertDetails alert={alert} />
    case "ASSETS_MAC_DUPLICATE":
    case "ASSETS_IDENTITY_CHANGED":
    case "ASSETS_MAC_CHANGED":
      return <AssetIdentityAlertDetails alert={alert} />
    case "ASSETS_VAMPIRE":
      return <AssetVampireAlertDetails alert={alert} />
    case "SEGMENTATION_POLICY_CROSSED":
    case "SEGMENTATION_POLICY_ATTEMPT":
      return <SegmentationPolicyAlertDetails alert={alert} />
    default:
      return <GenericAlertDetails alert={alert} />
  }

}

export default AlertDetails;