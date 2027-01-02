import validateStringNotEmpty from "./validators/StringNotEmptyValidator";
import validatePortNumberValid from "./validators/PortNumberValidator";
import validateDNSDataTypeValid from "./validators/DNSTypeValidator";
import validateCIDRValid from "./validators/CIDRValidator";
import validateIPAddressValid from "./validators/IPAddressValidator";
import validateMACAddressValid from "./validators/MACAddressValidator";
import validateNumber from "./validators/NumberValidator";
import validateEnum from "./validators/EnumValidator";
import {
  ALLOWED_COMPLETION_STATUS_VALUES, COMPLETION_STATUS_SELECT_OPTIONS,
} from "./validators/CompletionStatusValidator";
import {ACTIVE_STATUS_SELECT_OPTIONS, ALLOWED_ACTIVE_STATUS_VALUES} from "./validators/ActiveStatusValidator";
import {
  ALLOWED_L4_SESSION_STATE_VALUES,
  L4_SESSION_STATE_SELECT_OPTIONS
} from "./validators/L4SessionStateValidator";
import {
  ALLOWED_L4_CONNECTION_TYPE_VALUES,
  L4_CONNECTION_TYPE_SELECT_OPTIONS
} from "./validators/L4ConnectionTypeValidator";
import {
  ALLOWED_CONNECTION_STATUS_VALUES,
  CONNECTION_STATUS_SELECT_OPTIONS
} from "./validators/ConnectionStatusValidator";
import {ALLOWED_TLS_VERSION_VALUES, TLS_VERSION_SELECT_OPTIONS} from "./validators/TLSVersionValidator";
import {
  ALLOWED_PUBLIC_KEY_ALGORITHM_VALUES,
  PUBLIC_KEY_ALGORITHM_SELECT_OPTIONS
} from "./validators/PublicKeyAlgorithmValidator";
import {
  ALLOWED_SIGNATURE_ALGORITHM_VALUES,
  SIGNATURE_ALGORITHM_SELECT_OPTIONS
} from "./validators/SignatureAlgorithmValidator";
import {
  ALLOWED_CERTIFICATE_SOURCE_VALUES,
  CERTIFICATE_SOURCE_SELECT_OPTIONS
} from "./validators/CertificateSourceValidator";
import {ALLOWED_TLS_ALERT_VALUES, TLS_ALERT_SELECT_OPTIONS} from "./validators/TLSAlertValidator";
import {
  ALLOWED_ETHERNET_MONITOR_TYPE_VALUES,
  ETHERNET_MONITOR_TYPE_SELECT_OPTIONS
} from "./validators/EthernetMonitorTypeValidator";
import {
  ALLOWED_DOT11_MONITOR_TYPE_VALUES,
  DOT11_MONITOR_TYPE_SELECT_OPTIONS
} from "./validators/Dot11MonitorTypeValidator";
import {
  ALLOWED_BLUETOOTH_MONITOR_TYPE_VALUES,
  BLUETOOTH_MONITOR_TYPE_SELECT_OPTIONS
} from "./validators/BluetoothMonitorTypeValidator";
import {ALLOWED_BEACON_TYPE_VALUES, BEACON_TYPE_SELECT_OPTIONS} from "./validators/BeaconTypeValidator";
import {
  ALLOWED_BEACON_CLASSIFICATION_VALUES,
  BEACON_CLASSIFICATION_SELECT_OPTIONS
} from "./validators/BeaconClassificationValidator";
import {ALLOWED_RECON_SCAN_TYPE_VALUES, RECON_SCAN_TYPE_SELECT_OPTIONS} from "./validators/ReconScanTypeValidator";
import {ALLOWED_SPOOFING_TYPE_VALUES, SPOOFING_TYPE_SELECT_OPTIONS} from "./validators/SpoofingTypeValidator";
import {ALLOWED_DISCO_TYPE_VALUES, DISCO_TYPE_SELECT_OPTIONS} from "./validators/DiscoTypeValidator";
import {ALLOWED_DISCO_ANOMALY_TYPE_VALUES, DISCO_ANOMALY_TYPE_SELECT_OPTIONS} from "./validators/DiscoAnomalyTypeValidator";
import {
  ADVERTISEMENT_ANOMALY_TYPE_SELECT_OPTIONS,
  ALLOWED_ADVERTISEMENT_ANOMALY_TYPE_VALUES
} from "./validators/AdvertisementAnomalyTypeValidator";
import {ALLOWED_BANDIT_SOURCE_VALUES, BANDIT_SOURCE_SELECT_OPTIONS} from "./validators/BanditSourceValidator";
import {
  ALLOWED_CHANNEL_SWITCH_ANOMALY_VALUES,
  ALLOWED_CHANNEL_SWITCH_FRAME_TYPE_VALUES,
  ALLOWED_CHANNEL_SWITCH_OUTCOME_VALUES,
  CHANNEL_SWITCH_ANOMALY_SELECT_OPTIONS,
  CHANNEL_SWITCH_FRAME_TYPE_SELECT_OPTIONS,
  CHANNEL_SWITCH_OUTCOME_SELECT_OPTIONS
} from "./validators/ChannelSwitchValidators";
import {
  ALLOWED_DHCP_SPOOFING_FINDING_TYPE_VALUES,
  DHCP_SPOOFING_FINDING_TYPE_SELECT_OPTIONS
} from "./validators/DhcpSpoofingFindingTypeValidator";
import {
  ALLOWED_DHCP_SPOOFING_PROTOCOL_VALUES,
  DHCP_SPOOFING_PROTOCOL_SELECT_OPTIONS
} from "./validators/DhcpSpoofingProtocolValidator";
import {
  ALLOWED_RECON_TARGET_OUTCOME_VALUES,
  RECON_TARGET_OUTCOME_SELECT_OPTIONS
} from "./validators/ReconTargetOutcomeValidator";
import {ALLOWED_ICMP_TYPE_VALUES, ICMP_TYPE_SELECT_OPTIONS} from "./validators/IcmpTypeValidator";
import {ALLOWED_TRACEROUTE_PROTOCOL_VALUES, TRACEROUTE_PROTOCOL_SELECT_OPTIONS} from "./validators/TracerouteProtocolValidator";
import {ALLOWED_ASSET_CHANGE_TYPE_VALUES, ASSET_CHANGE_TYPE_SELECT_OPTIONS} from "./validators/AssetChangeTypeValidator";
import {ALLOWED_SEGMENT_KIND_VALUES, SEGMENT_KIND_SELECT_OPTIONS} from "./validators/SegmentKindValidator";
import {ALLOWED_VPN_TYPE_VALUES, VPN_TYPE_SELECT_OPTIONS} from "./validators/VpnTypeValidator";
import {
  ALLOWED_VNC_AUTHENTICATION_VALUES,
  VNC_AUTHENTICATION_SELECT_OPTIONS
} from "./validators/VncAuthenticationValidator";
import {ALLOWED_RDP_NEGOTIATION_VALUES, RDP_NEGOTIATION_SELECT_OPTIONS} from "./validators/RdpNegotiationValidator";
import {
  ALLOWED_REMOTE_ACCESS_AUTHENTICATION_VALUES,
  REMOTE_ACCESS_AUTHENTICATION_SELECT_OPTIONS
} from "./validators/RemoteAccessAuthenticationValidator";
import {isValidUUID} from "../../../util/Tools";
import {
  ALLOWED_SEGMENTATION_POLICY_STATUS_VALUES,
  SEGMENTATION_POLICY_STATUS_SELECT_OPTIONS
} from "./validators/SegmentationPolicyStatusValidator";
import {
  ALLOWED_SEGMENTATION_FINDING_CLASS_VALUES,
  SEGMENTATION_FINDING_CLASS_SELECT_OPTIONS
} from "./validators/SegmentationFindingClassValidator";
import {
  ALLOWED_SEGMENTATION_OUTCOME_VALUES,
  SEGMENTATION_OUTCOME_SELECT_OPTIONS
} from "./validators/SegmentationOutcomeValidator";
import {
  ALLOWED_SEGMENTATION_VERDICT_VALUES,
  SEGMENTATION_VERDICT_SELECT_OPTIONS
} from "./validators/SegmentationVerdictValidator";

export const FILTER_TYPE = {
  STRING: {
    name: "string",
    validators: [validateStringNotEmpty],
    placeholder: null
  },
  UUID: {
    name: "uuid",
    validators: [validateStringNotEmpty],
    placeholder: null
  },
  STRING_ARRAY: {
    name: "stringarray",
    validators: [validateStringNotEmpty],
    placeholder: null
  },
  NUMERIC: {
    name: "numeric",
    validators: [validateNumber],
    placeholder: null
  },
  BOOLEAN: {
    name: "boolean",
    validators: [(value) => value === "true" || value === "false"],
    placeholder: null
  },
  IP_ADDRESS: {
    name: "ip_address",
    validators: [validateIPAddressValid],
    placeholder: "172.16.0.1"
  },
  MAC_ADDRESS: {
    name: "mac_address",
    validators: [validateMACAddressValid],
    placeholder: "00:00:00:00:00:00"
  },
  PORT_NUMBER: {
    name: "port_number",
    validators: [validatePortNumberValid],
    placeholder: null
  },
  DNS_TYPE: {
    name: "dns_type",
    validators: [validateDNSDataTypeValid],
    placeholder: "CNAME"
  },
  L4_SESSION_TYPE: {
    name: "l4_session_type",
    validators: [(value) => validateEnum(["TCP", "UDP"], value)],
    placeholder: "TCP"
  },
  L4_SESSION_STATE: {
    name: "l4_session_state",
    validators: [
        (value) => validateEnum(ALLOWED_L4_SESSION_STATE_VALUES, value, true)
    ],
    placeholder: "Established"
  },
  COMPLETION_STATUS: {
    name: "completion_status",
    validators: [
      (value) => validateEnum(ALLOWED_COMPLETION_STATUS_VALUES, value, true)
    ],
    placeholder: "Complete"
  },
  ACTIVE_STATUS: {
    name: "active_status",
    validators: [
      (value) => validateEnum(ALLOWED_ACTIVE_STATUS_VALUES, value, true)
    ],
    placeholder: "Active"
  },
  L4_CONNECTION_TYPE: {
    name: "l4_connection_type",
    validators: [
      (value) => validateEnum(ALLOWED_L4_CONNECTION_TYPE_VALUES, value, true)
    ],
    placeholder: "UDP"
  },
  CONNECTION_STATUS: {
    name: "connection_status",
    validators: [
      (value) => validateEnum(ALLOWED_CONNECTION_STATUS_VALUES, value)
    ],
    placeholder: "Active"
  },
  TLS_VERSION: {
    name: "tls_version",
    validators: [
      (value) => validateEnum(ALLOWED_TLS_VERSION_VALUES, value)
    ],
    placeholder: "TLSv1.3"
  },
  ASSET_CHANGE_TYPE: {
    name: "asset_change_type",
    validators: [
      (value) => validateEnum(ALLOWED_ASSET_CHANGE_TYPE_VALUES, value)
    ],
    placeholder: null
  },
  PUBLIC_KEY_ALGORITHM: {
    name: "public_key_algorithm",
    validators: [
      (value) => validateEnum(ALLOWED_PUBLIC_KEY_ALGORITHM_VALUES, value)
    ],
    placeholder: "RSA"
  },
  SIGNATURE_ALGORITHM: {
    name: "signature_algorithm",
    validators: [
      (value) => validateEnum(ALLOWED_SIGNATURE_ALGORITHM_VALUES, value)
    ],
    placeholder: "SHA256withRSA"
  },
  CERTIFICATE_SOURCE: {
    name: "certificate_source",
    validators: [
      (value) => validateEnum(ALLOWED_CERTIFICATE_SOURCE_VALUES, value)
    ],
    placeholder: "TLS"
  },
  TLS_ALERT: {
    name: "tls_alert",
    validators: [
      (value) => validateEnum(ALLOWED_TLS_ALERT_VALUES, String(value))
    ],
    placeholder: "handshake_failure"
  },
  ETHERNET_MONITOR_TYPE: {
    name: "ethernet_monitor_type",
    validators: [
      (value) => validateEnum(ALLOWED_ETHERNET_MONITOR_TYPE_VALUES, value)
    ],
    placeholder: "ETHERNET_L4_SESSION"
  },
  DOT11_MONITOR_TYPE: {
    name: "dot11_monitor_type",
    validators: [
      (value) => validateEnum(ALLOWED_DOT11_MONITOR_TYPE_VALUES, value)
    ],
    placeholder: "DOT11_BSSID"
  },
  BLUETOOTH_MONITOR_TYPE: {
    name: "bluetooth_monitor_type",
    validators: [
      (value) => validateEnum(ALLOWED_BLUETOOTH_MONITOR_TYPE_VALUES, value)
    ],
    placeholder: "BLUETOOTH_DEVICE"
  },
  BEACON_TYPE: {
    name: "beacon_type",
    validators: [
      (value) => validateEnum(ALLOWED_BEACON_TYPE_VALUES, value)
    ],
    placeholder: "TLS"
  },
  BEACON_CLASSIFICATION: {
    name: "beacon_classification",
    validators: [
      (value) => validateEnum(ALLOWED_BEACON_CLASSIFICATION_VALUES, value)
    ],
    placeholder: "UNKNOWN"
  },
  RECON_SCAN_TYPE: {
    name: "recon_scan_type",
    validators: [
      (value) => validateEnum(ALLOWED_RECON_SCAN_TYPE_VALUES, value)
    ],
    placeholder: "TCP_PORT_SCAN"
  },
  SPOOFING_TYPE: {
    name: "spoofing_type",
    validators: [
      (value) => validateEnum(ALLOWED_SPOOFING_TYPE_VALUES, value)
    ],
    placeholder: "ARP"
  },
  DISCO_TYPE: {
    name: "disco_type",
    validators: [
      (value) => validateEnum(ALLOWED_DISCO_TYPE_VALUES, value)
    ],
    placeholder: "DEAUTHENTICATION"
  },
  DISCO_ANOMALY_TYPE: {
    name: "disco_anomaly_type",
    validators: [
      (value) => validateEnum(ALLOWED_DISCO_ANOMALY_TYPE_VALUES, value)
    ],
    placeholder: "REPEATED_FRAMES"
  },
  ADVERTISEMENT_ANOMALY_TYPE: {
    name: "advertisement_anomaly_type",
    validators: [
      (value) => validateEnum(ALLOWED_ADVERTISEMENT_ANOMALY_TYPE_VALUES, value)
    ],
    placeholder: "MULTIPLE_SSIDS"
  },
  BANDIT_SOURCE: {
    name: "bandit_source",
    validators: [
      (value) => validateEnum(ALLOWED_BANDIT_SOURCE_VALUES, value)
    ],
    placeholder: "CONNECT"
  },
  ACCESS_POINT_FINGERPRINT: {
    name: "access_point_fingerprint",
    validators: [(value) => /^[0-9a-f]{64}$/.test(value)],
    placeholder: null
  },
  CHANNEL_SWITCH_FRAME_TYPE: {
    name: "channel_switch_frame_type",
    validators: [
      (value) => validateEnum(ALLOWED_CHANNEL_SWITCH_FRAME_TYPE_VALUES, value)
    ],
    placeholder: "BEACON"
  },
  CHANNEL_SWITCH_ANOMALY: {
    name: "channel_switch_anomaly",
    validators: [
      (value) => validateEnum(ALLOWED_CHANNEL_SWITCH_ANOMALY_VALUES, value)
    ],
    placeholder: "INVALID_CHANNEL"
  },
  CHANNEL_SWITCH_OUTCOME: {
    name: "channel_switch_outcome",
    validators: [
      (value) => validateEnum(ALLOWED_CHANNEL_SWITCH_OUTCOME_VALUES, value)
    ],
    placeholder: "STAYED"
  },
  DHCP_SPOOFING_FINDING_TYPE: {
    name: "dhcp_spoofing_finding_type",
    validators: [
      (value) => validateEnum(ALLOWED_DHCP_SPOOFING_FINDING_TYPE_VALUES, value)
    ],
    placeholder: "ROGUE_SERVER"
  },
  DHCP_SPOOFING_PROTOCOL: {
    name: "dhcp_spoofing_protocol",
    validators: [
      (value) => validateEnum(ALLOWED_DHCP_SPOOFING_PROTOCOL_VALUES, value)
    ],
    placeholder: "DHCP"
  },
  RECON_TARGET_OUTCOME: {
    name: "recon_target_outcome",
    validators: [
      (value) => validateEnum(ALLOWED_RECON_TARGET_OUTCOME_VALUES, value)
    ],
    placeholder: "OPEN"
  },
  ICMP_TYPE: {
    name: "icmp_type",
    validators: [
      (value) => validateEnum(ALLOWED_ICMP_TYPE_VALUES, value)
    ],
    placeholder: "8"
  },
  TRACEROUTE_PROTOCOL: {
    name: "traceroute_protocol",
    validators: [
      (value) => validateEnum(ALLOWED_TRACEROUTE_PROTOCOL_VALUES, value)
    ],
    placeholder: "6"
  },
  SEGMENT_KIND: {
    name: "segment_kind",
    validators: [
      (value) => validateEnum(ALLOWED_SEGMENT_KIND_VALUES, value)
    ],
    placeholder: "INTERNAL"
  },
  VPN_TYPE: {
    name: "vpn_type",
    validators: [
      (value) => validateEnum(ALLOWED_VPN_TYPE_VALUES, value)
    ],
    placeholder: "WireGuard"
  },
  VNC_AUTHENTICATION: {
    name: "vnc_authentication",
    validators: [
      (value) => validateEnum(ALLOWED_VNC_AUTHENTICATION_VALUES, value)
    ],
    placeholder: "Failed"
  },
  RDP_NEGOTIATION: {
    name: "rdp_negotiation",
    validators: [
      (value) => validateEnum(ALLOWED_RDP_NEGOTIATION_VALUES, value)
    ],
    placeholder: "Failed"
  },
  REMOTE_ACCESS_AUTHENTICATION: {
    name: "remote_access_authentication",
    validators: [
      (value) => validateEnum(ALLOWED_REMOTE_ACCESS_AUTHENTICATION_VALUES, value)
    ],
    placeholder: "Failed"
  },
  ASSET_TAG: {
    name: "asset_tag",
    validators: [isValidUUID],
    placeholder: null
  },
  SEGMENTATION_POLICY_STATUS: {
    name: "segmentation_policy_status",
    validators: [
      (value) => validateEnum(ALLOWED_SEGMENTATION_POLICY_STATUS_VALUES, value)
    ],
    placeholder: "ACTIVE"
  },
  SEGMENTATION_FINDING_CLASS: {
    name: "segmentation_finding_class",
    validators: [
      (value) => validateEnum(ALLOWED_SEGMENTATION_FINDING_CLASS_VALUES, value)
    ],
    placeholder: "CROSSED"
  },
  SEGMENTATION_OUTCOME: {
    name: "segmentation_outcome",
    validators: [
      (value) => validateEnum(ALLOWED_SEGMENTATION_OUTCOME_VALUES, value)
    ],
    placeholder: "CONNECTED"
  },
  // Only evaluated in the browser, on the observed traffic of a policy. The node does not know it.
  SEGMENTATION_VERDICT: {
    name: "segmentation_verdict",
    validators: [
      (value) => validateEnum(ALLOWED_SEGMENTATION_VERDICT_VALUES, value)
    ],
    placeholder: "VIOLATION"
  }
}

export const FIELD_TYPE = {
  ANY_TEXT: "any_text",
  REGEX_TEXT: "regex_text",
  NUMBER: "any_number",
  NUMBER_POSITIVE: "positive_number",
  CIDR: "cidr",
  SELECT: "select",
  NO_VALUE: "none"
}

export const OPERATORS = {
  EQUALS: {
    name: "equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    field_type: FIELD_TYPE.ANY_TEXT
  },
  NOT_EQUALS: {
    name: "not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    field_type: FIELD_TYPE.ANY_TEXT
  },
  EQUALS_NUMERIC: {
    name: "equals_numeric",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    field_type: FIELD_TYPE.NUMBER
  },
  NOT_EQUALS_NUMERIC: {
    name: "not_equals_numeric",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    field_type: FIELD_TYPE.NUMBER
  },
  REGEX_MATCH: {
    name: "regex_match",
    sign: "~=",
    placeholder: null,
    no_value: false,
    validators: [validateStringNotEmpty],
    field_type: FIELD_TYPE.REGEX_TEXT
  },
  NOT_REGEX_MATCH: {
    name: "not_regex_match",
    sign: "!~=",
    placeholder: null,
    no_value: false,
    validators: [validateStringNotEmpty],
    field_type: FIELD_TYPE.REGEX_TEXT
  },
  STARTS_WITH: {
    name: "starts_with",
    sign: "Starts with",
    placeholder: null,
    no_value: false,
    validators: [validateStringNotEmpty],
    field_type: FIELD_TYPE.ANY_TEXT
  },
  ENDS_WITH: {
    name: "ends_with",
    sign: "Ends with",
    placeholder: null,
    no_value: false,
    validators: [validateStringNotEmpty],
    field_type: FIELD_TYPE.ANY_TEXT
  },
  LENGTH_EQUALS: {
    name: "length_equals",
    sign: "Length equals",
    placeholder: null,
    no_value: false,
    validators: [validateNumber],
    field_type: FIELD_TYPE.NUMBER_POSITIVE
  },
  LENGTH_GREATER_THAN: {
    name: "length_greater_than",
    sign: "Length greater than",
    placeholder: null,
    no_value: false,
    validators: [validateNumber],
    field_type: FIELD_TYPE.NUMBER_POSITIVE
  },
  LENGTH_SMALLER_THAN: {
    name: "length_smaller_than",
    sign: "Length smaller than",
    placeholder: null,
    no_value: false,
    validators: [validateNumber],
    field_type: FIELD_TYPE.NUMBER_POSITIVE
  },
  IS_NULL: {
    name: "is_null",
    sign: "Is empty",
    placeholder: null,
    no_value: true,
    validators: [() => { return true; }],
    field_type: FIELD_TYPE.NO_VALUE
  },
  IS_NOT_NULL: {
    name: "is_not_null",
    sign: "Is not empty",
    placeholder: null,
    no_value: true,
    validators: [() => { return true; }],
    field_type: FIELD_TYPE.NO_VALUE
  },
  GREATER_THAN: {
    name: "greater_than",
    sign: ">",
    placeholder: null,
    no_value: false,
    validators: [],
    field_type: FIELD_TYPE.NUMBER
  },
  SMALLER_THAN: {
    name: "smaller_than",
    sign: "<",
    placeholder: null,
    no_value: false,
    validators: [],
    field_type: FIELD_TYPE.NUMBER
  },
  IN_CIDR: {
    name: "in_cidr",
    sign: "IN CIDR",
    placeholder: "172.16.0.0/24",
    no_value: false,
    validators: [validateCIDRValid],
    field_type: FIELD_TYPE.CIDR
  },
  NOT_IN_CIDR: {
    name: "not_in_cidr",
    sign: "NOT IN CIDR",
    placeholder: "172.16.0.0/24",
    no_value: false,
    validators: [validateCIDRValid],
    field_type: FIELD_TYPE.CIDR
  },
  IS_PRIVATE: {
    name: "is_private",
    sign: "IS PRIVATE",
    placeholder: null,
    no_value: true,
    validators: [() => { return true; }],
    field_type: FIELD_TYPE.NO_VALUE
  },
  IS_NOT_PRIVATE: {
    name: "is_not_private",
    sign: "IS NOT PRIVATE",
    placeholder: null,
    no_value: true,
    validators: [() => { return true; }],
    field_type: FIELD_TYPE.NO_VALUE
  },
  IS_CGNAT: {
    name: "is_cgnat",
    sign: "IS CGNAT",
    placeholder: null,
    no_value: true,
    validators: [() => { return true; }],
    field_type: FIELD_TYPE.NO_VALUE
  },
  IS_NOT_CGNAT: {
    name: "is_not_cgnat",
    sign: "IS NOT CGNAT",
    placeholder: null,
    no_value: true,
    validators: [() => { return true; }],
    field_type: FIELD_TYPE.NO_VALUE
  },
  IS_LINK_LOCAL: {
    name: "is_link_local",
    sign: "IS LINK-LOCAL",
    placeholder: null,
    no_value: true,
    validators: [() => { return true; }],
    field_type: FIELD_TYPE.NO_VALUE
  },
  IS_NOT_LINK_LOCAL: {
    name: "is_not_link_local",
    sign: "IS NOT LINK-LOCAL",
    placeholder: null,
    no_value: true,
    validators: [() => { return true; }],
    field_type: FIELD_TYPE.NO_VALUE
  },
  IS_IPV4: {
    name: "is_ipv4",
    sign: "IS IPV4",
    placeholder: null,
    no_value: true,
    validators: [() => { return true; }],
    field_type: FIELD_TYPE.NO_VALUE
  },
  IS_IPV6: {
    name: "is_ipv6",
    sign: "IS IPV6",
    placeholder: null,
    no_value: true,
    validators: [() => { return true; }],
    field_type: FIELD_TYPE.NO_VALUE
  },
  CONTAINS: {
    name: "contains",
    sign: "Contains",
    placeholder: null,
    no_value: false,
    validators: [validateStringNotEmpty],
    field_type: FIELD_TYPE.ANY_TEXT
  },
  NOT_CONTAINS: {
    name: "not_contains",
    sign: "Does not contain",
    placeholder: null,
    no_value: false,
    validators: [validateStringNotEmpty],
    field_type: FIELD_TYPE.ANY_TEXT
  },
  IS_EMPTY: {
    name: "is_empty",
    sign: "Is empty",
    placeholder: null,
    no_value: true,
    validators: [() => { return true; }],
    field_type: FIELD_TYPE.NO_VALUE
  },
  IS_NOT_EMPTY: {
    name: "is_not_empty",
    sign: "Is not empty",
    placeholder: null,
    no_value: true,
    validators: [() => { return true; }],
    field_type: FIELD_TYPE.NO_VALUE
  },
  BOOLEAN: {
    name: "boolean",
    sign: "==",
    placeholder: null,
    no_value: false,
    options: [
      {name: "True", value: "true"},
      {name: "False", value: "false"}
    ],
    validators: [(value) => value === "true" || value === "false"],
    field_type: FIELD_TYPE.SELECT
  },
  COMPLETION_STATUS_EQUALS: {
    name: "completion_status_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: COMPLETION_STATUS_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  COMPLETION_STATUS_NOT_EQUALS: {
    name: "completion_status_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: COMPLETION_STATUS_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  ACTIVE_STATUS_EQUALS: {
    name: "active_status_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: ACTIVE_STATUS_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  ACTIVE_STATUS_NOT_EQUALS: {
    name: "active_status_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: ACTIVE_STATUS_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  L4_SESSION_STATE_EQUALS: {
    name: "l4_session_state_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: L4_SESSION_STATE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  L4_SESSION_STATE_NOT_EQUALS: {
    name: "l4_session_state_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: L4_SESSION_STATE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  L4_CONNECTION_TYPE_EQUALS: {
    name: "l4_connection_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: L4_CONNECTION_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  L4_CONNECTION_TYPE_NOT_EQUALS: {
    name: "l4_connection_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: L4_CONNECTION_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  CONNECTION_STATUS_EQUALS: {
    name: "connection_status_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: CONNECTION_STATUS_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  CONNECTION_STATUS_NOT_EQUALS: {
    name: "connection_status_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: CONNECTION_STATUS_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  ETHERNET_MONITOR_TYPE_EQUALS: {
    name: "ethernet_monitor_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: ETHERNET_MONITOR_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  ETHERNET_MONITOR_TYPE_NOT_EQUALS: {
    name: "ethernet_monitor_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: ETHERNET_MONITOR_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  DOT11_MONITOR_TYPE_EQUALS: {
    name: "dot11_monitor_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: DOT11_MONITOR_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  DOT11_MONITOR_TYPE_NOT_EQUALS: {
    name: "dot11_monitor_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: DOT11_MONITOR_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  BLUETOOTH_MONITOR_TYPE_EQUALS: {
    name: "bluetooth_monitor_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: BLUETOOTH_MONITOR_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  BLUETOOTH_MONITOR_TYPE_NOT_EQUALS: {
    name: "bluetooth_monitor_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: BLUETOOTH_MONITOR_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  BEACON_TYPE_EQUALS: {
    name: "beacon_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: BEACON_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  BEACON_TYPE_NOT_EQUALS: {
    name: "beacon_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: BEACON_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  BEACON_CLASSIFICATION_EQUALS: {
    name: "beacon_classification_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: BEACON_CLASSIFICATION_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  BEACON_CLASSIFICATION_NOT_EQUALS: {
    name: "beacon_classification_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: BEACON_CLASSIFICATION_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  RECON_SCAN_TYPE_EQUALS: {
    name: "recon_scan_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: RECON_SCAN_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  RECON_SCAN_TYPE_NOT_EQUALS: {
    name: "recon_scan_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: RECON_SCAN_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  SPOOFING_TYPE_EQUALS: {
    name: "spoofing_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SPOOFING_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  SPOOFING_TYPE_NOT_EQUALS: {
    name: "spoofing_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SPOOFING_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  DISCO_TYPE_EQUALS: {
    name: "disco_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: DISCO_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  DISCO_TYPE_NOT_EQUALS: {
    name: "disco_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: DISCO_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  DISCO_ANOMALY_TYPE_EQUALS: {
    name: "disco_anomaly_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: DISCO_ANOMALY_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  DISCO_ANOMALY_TYPE_NOT_EQUALS: {
    name: "disco_anomaly_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: DISCO_ANOMALY_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  ADVERTISEMENT_ANOMALY_TYPE_EQUALS: {
    name: "advertisement_anomaly_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: ADVERTISEMENT_ANOMALY_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  ADVERTISEMENT_ANOMALY_TYPE_NOT_EQUALS: {
    name: "advertisement_anomaly_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: ADVERTISEMENT_ANOMALY_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  BANDIT_SOURCE_EQUALS: {
    name: "bandit_source_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: BANDIT_SOURCE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  BANDIT_SOURCE_NOT_EQUALS: {
    name: "bandit_source_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: BANDIT_SOURCE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  CHANNEL_SWITCH_FRAME_TYPE_EQUALS: {
    name: "channel_switch_frame_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: CHANNEL_SWITCH_FRAME_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  CHANNEL_SWITCH_FRAME_TYPE_NOT_EQUALS: {
    name: "channel_switch_frame_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: CHANNEL_SWITCH_FRAME_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  CHANNEL_SWITCH_ANOMALY_CONTAINS: {
    name: "channel_switch_anomaly_contains",
    sign: "Contains",
    placeholder: null,
    no_value: false,
    validators: [],
    options: CHANNEL_SWITCH_ANOMALY_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  CHANNEL_SWITCH_ANOMALY_NOT_CONTAINS: {
    name: "channel_switch_anomaly_not_contains",
    sign: "Does not contain",
    placeholder: null,
    no_value: false,
    validators: [],
    options: CHANNEL_SWITCH_ANOMALY_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  CHANNEL_SWITCH_OUTCOME_EQUALS: {
    name: "channel_switch_outcome_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: CHANNEL_SWITCH_OUTCOME_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  CHANNEL_SWITCH_OUTCOME_NOT_EQUALS: {
    name: "channel_switch_outcome_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: CHANNEL_SWITCH_OUTCOME_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  DHCP_SPOOFING_FINDING_TYPE_EQUALS: {
    name: "dhcp_spoofing_finding_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: DHCP_SPOOFING_FINDING_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  DHCP_SPOOFING_FINDING_TYPE_NOT_EQUALS: {
    name: "dhcp_spoofing_finding_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: DHCP_SPOOFING_FINDING_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  DHCP_SPOOFING_PROTOCOL_EQUALS: {
    name: "dhcp_spoofing_protocol_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: DHCP_SPOOFING_PROTOCOL_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  DHCP_SPOOFING_PROTOCOL_NOT_EQUALS: {
    name: "dhcp_spoofing_protocol_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: DHCP_SPOOFING_PROTOCOL_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  RECON_TARGET_OUTCOME_EQUALS: {
    name: "recon_target_outcome_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: RECON_TARGET_OUTCOME_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  RECON_TARGET_OUTCOME_NOT_EQUALS: {
    name: "recon_target_outcome_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: RECON_TARGET_OUTCOME_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  ICMP_TYPE_EQUALS: {
    name: "icmp_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: ICMP_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  ICMP_TYPE_NOT_EQUALS: {
    name: "icmp_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: ICMP_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  PROTOCOL_EQUALS: {
    name: "protocol_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: TRACEROUTE_PROTOCOL_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  PROTOCOL_NOT_EQUALS: {
    name: "protocol_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: TRACEROUTE_PROTOCOL_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  ASSET_CHANGE_TYPE_EQUALS: {
    name: "asset_change_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: ASSET_CHANGE_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  ASSET_CHANGE_TYPE_NOT_EQUALS: {
    name: "asset_change_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: ASSET_CHANGE_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  TLS_VERSION_EQUALS: {
    name: "tls_version_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: TLS_VERSION_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  TLS_VERSION_NOT_EQUALS: {
    name: "tls_version_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: TLS_VERSION_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  PUBLIC_KEY_ALGORITHM_EQUALS: {
    name: "public_key_algorithm_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: PUBLIC_KEY_ALGORITHM_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  PUBLIC_KEY_ALGORITHM_NOT_EQUALS: {
    name: "public_key_algorithm_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: PUBLIC_KEY_ALGORITHM_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  SIGNATURE_ALGORITHM_EQUALS: {
    name: "signature_algorithm_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SIGNATURE_ALGORITHM_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  SIGNATURE_ALGORITHM_NOT_EQUALS: {
    name: "signature_algorithm_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SIGNATURE_ALGORITHM_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  CERTIFICATE_SOURCE_EQUALS: {
    name: "certificate_source_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: CERTIFICATE_SOURCE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  CERTIFICATE_SOURCE_NOT_EQUALS: {
    name: "certificate_source_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: CERTIFICATE_SOURCE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  TLS_ALERT_CONTAINS: {
    name: "tls_alert_contains",
    sign: "Contains",
    placeholder: null,
    no_value: false,
    validators: [],
    options: TLS_ALERT_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  TLS_ALERT_NOT_CONTAINS: {
    name: "tls_alert_not_contains",
    sign: "Does not contain",
    placeholder: null,
    no_value: false,
    validators: [],
    options: TLS_ALERT_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  ASSET_TAG_EQUALS: {
    name: "asset_tag_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: [],
    dynamic_options: "asset_tags",
    field_type: FIELD_TYPE.SELECT
  },
  ASSET_TAG_NOT_EQUALS: {
    name: "asset_tag_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: [],
    dynamic_options: "asset_tags",
    field_type: FIELD_TYPE.SELECT
  },
  SEGMENT_KIND_EQUALS: {
    name: "segment_kind_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SEGMENT_KIND_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  SEGMENT_KIND_NOT_EQUALS: {
    name: "segment_kind_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SEGMENT_KIND_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  VPN_TYPE_EQUALS: {
    name: "vpn_type_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: VPN_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  VPN_TYPE_NOT_EQUALS: {
    name: "vpn_type_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: VPN_TYPE_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  VNC_AUTHENTICATION_EQUALS: {
    name: "vnc_authentication_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: VNC_AUTHENTICATION_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  VNC_AUTHENTICATION_NOT_EQUALS: {
    name: "vnc_authentication_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: VNC_AUTHENTICATION_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  RDP_NEGOTIATION_EQUALS: {
    name: "rdp_negotiation_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: RDP_NEGOTIATION_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  RDP_NEGOTIATION_NOT_EQUALS: {
    name: "rdp_negotiation_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: RDP_NEGOTIATION_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  REMOTE_ACCESS_AUTHENTICATION_EQUALS: {
    name: "remote_access_authentication_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: REMOTE_ACCESS_AUTHENTICATION_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  REMOTE_ACCESS_AUTHENTICATION_NOT_EQUALS: {
    name: "remote_access_authentication_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: REMOTE_ACCESS_AUTHENTICATION_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  SEGMENTATION_POLICY_STATUS_EQUALS: {
    name: "segmentation_policy_status_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SEGMENTATION_POLICY_STATUS_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  SEGMENTATION_POLICY_STATUS_NOT_EQUALS: {
    name: "segmentation_policy_status_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SEGMENTATION_POLICY_STATUS_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  SEGMENTATION_FINDING_CLASS_EQUALS: {
    name: "segmentation_finding_class_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SEGMENTATION_FINDING_CLASS_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  SEGMENTATION_FINDING_CLASS_NOT_EQUALS: {
    name: "segmentation_finding_class_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SEGMENTATION_FINDING_CLASS_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  SEGMENTATION_OUTCOME_EQUALS: {
    name: "segmentation_outcome_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SEGMENTATION_OUTCOME_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  SEGMENTATION_OUTCOME_NOT_EQUALS: {
    name: "segmentation_outcome_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SEGMENTATION_OUTCOME_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  SEGMENTATION_VERDICT_EQUALS: {
    name: "segmentation_verdict_equals",
    sign: "==",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SEGMENTATION_VERDICT_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  },
  SEGMENTATION_VERDICT_NOT_EQUALS: {
    name: "segmentation_verdict_not_equals",
    sign: "!=",
    placeholder: null,
    no_value: false,
    validators: [],
    options: SEGMENTATION_VERDICT_SELECT_OPTIONS,
    field_type: FIELD_TYPE.SELECT
  }
}

export const operatorsOfType = (type) => {
  switch (type) {
    case FILTER_TYPE.L4_SESSION_STATE:
      return [
        OPERATORS.L4_SESSION_STATE_EQUALS,
        OPERATORS.L4_SESSION_STATE_NOT_EQUALS,
        OPERATORS.REGEX_MATCH,
        OPERATORS.NOT_REGEX_MATCH,
        OPERATORS.CONTAINS,
        OPERATORS.NOT_CONTAINS,
        OPERATORS.STARTS_WITH,
        OPERATORS.ENDS_WITH,
        OPERATORS.LENGTH_EQUALS,
        OPERATORS.LENGTH_GREATER_THAN,
        OPERATORS.LENGTH_SMALLER_THAN,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.STRING:
    case FILTER_TYPE.DNS_TYPE:
    case FILTER_TYPE.L4_SESSION_TYPE:
      return [
        OPERATORS.EQUALS,
        OPERATORS.NOT_EQUALS,
        OPERATORS.REGEX_MATCH,
        OPERATORS.NOT_REGEX_MATCH,
        OPERATORS.CONTAINS,
        OPERATORS.NOT_CONTAINS,
        OPERATORS.STARTS_WITH,
        OPERATORS.ENDS_WITH,
        OPERATORS.LENGTH_EQUALS,
        OPERATORS.LENGTH_GREATER_THAN,
        OPERATORS.LENGTH_SMALLER_THAN,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.MAC_ADDRESS:
      return [
        OPERATORS.EQUALS,
        OPERATORS.NOT_EQUALS,
        OPERATORS.REGEX_MATCH,
        OPERATORS.NOT_REGEX_MATCH,
        OPERATORS.CONTAINS,
        OPERATORS.NOT_CONTAINS,
        OPERATORS.STARTS_WITH,
        OPERATORS.ENDS_WITH,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.UUID:
      return [
        OPERATORS.EQUALS,
        OPERATORS.NOT_EQUALS,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.NUMERIC:
    case FILTER_TYPE.PORT_NUMBER:
      return [
        OPERATORS.EQUALS_NUMERIC,
        OPERATORS.NOT_EQUALS_NUMERIC,
        OPERATORS.GREATER_THAN,
        OPERATORS.SMALLER_THAN,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.BOOLEAN:
      return [
        OPERATORS.BOOLEAN,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.IP_ADDRESS:
      return [
        OPERATORS.EQUALS,
        OPERATORS.NOT_EQUALS,
        OPERATORS.REGEX_MATCH,
        OPERATORS.NOT_REGEX_MATCH,
        OPERATORS.CONTAINS,
        OPERATORS.NOT_CONTAINS,
        OPERATORS.STARTS_WITH,
        OPERATORS.ENDS_WITH,
        OPERATORS.IN_CIDR,
        OPERATORS.NOT_IN_CIDR,
        OPERATORS.IS_PRIVATE,
        OPERATORS.IS_NOT_PRIVATE,
        OPERATORS.IS_CGNAT,
        OPERATORS.IS_NOT_CGNAT,
        OPERATORS.IS_LINK_LOCAL,
        OPERATORS.IS_NOT_LINK_LOCAL,
        OPERATORS.IS_IPV4,
        OPERATORS.IS_IPV6,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.STRING_ARRAY:
      return [
          OPERATORS.CONTAINS,
          OPERATORS.NOT_CONTAINS,
          OPERATORS.IS_EMPTY,
          OPERATORS.IS_NOT_EMPTY
      ];
    case FILTER_TYPE.COMPLETION_STATUS:
      return [
        OPERATORS.COMPLETION_STATUS_EQUALS,
        OPERATORS.COMPLETION_STATUS_NOT_EQUALS,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.ACTIVE_STATUS:
      return [
        OPERATORS.ACTIVE_STATUS_EQUALS,
        OPERATORS.ACTIVE_STATUS_NOT_EQUALS,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.L4_CONNECTION_TYPE:
      return [
        OPERATORS.L4_CONNECTION_TYPE_EQUALS,
        OPERATORS.L4_CONNECTION_TYPE_NOT_EQUALS,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.CONNECTION_STATUS:
      return [
        OPERATORS.CONNECTION_STATUS_EQUALS,
        OPERATORS.CONNECTION_STATUS_NOT_EQUALS,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.TLS_VERSION:
      return [
        OPERATORS.TLS_VERSION_EQUALS,
        OPERATORS.TLS_VERSION_NOT_EQUALS,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.ASSET_CHANGE_TYPE:
      return [
        OPERATORS.ASSET_CHANGE_TYPE_EQUALS,
        OPERATORS.ASSET_CHANGE_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.PUBLIC_KEY_ALGORITHM:
      return [
        OPERATORS.PUBLIC_KEY_ALGORITHM_EQUALS,
        OPERATORS.PUBLIC_KEY_ALGORITHM_NOT_EQUALS,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.SIGNATURE_ALGORITHM:
      return [
        OPERATORS.SIGNATURE_ALGORITHM_EQUALS,
        OPERATORS.SIGNATURE_ALGORITHM_NOT_EQUALS,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.CERTIFICATE_SOURCE:
      return [
        OPERATORS.CERTIFICATE_SOURCE_EQUALS,
        OPERATORS.CERTIFICATE_SOURCE_NOT_EQUALS,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.TLS_ALERT:
      return [
        OPERATORS.TLS_ALERT_CONTAINS,
        OPERATORS.TLS_ALERT_NOT_CONTAINS,
        OPERATORS.IS_EMPTY,
        OPERATORS.IS_NOT_EMPTY
      ];
    case FILTER_TYPE.ETHERNET_MONITOR_TYPE:
      return [
        OPERATORS.ETHERNET_MONITOR_TYPE_EQUALS,
        OPERATORS.ETHERNET_MONITOR_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.DOT11_MONITOR_TYPE:
      return [
        OPERATORS.DOT11_MONITOR_TYPE_EQUALS,
        OPERATORS.DOT11_MONITOR_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.BLUETOOTH_MONITOR_TYPE:
      return [
        OPERATORS.BLUETOOTH_MONITOR_TYPE_EQUALS,
        OPERATORS.BLUETOOTH_MONITOR_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.BEACON_TYPE:
      return [
        OPERATORS.BEACON_TYPE_EQUALS,
        OPERATORS.BEACON_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.BEACON_CLASSIFICATION:
      return [
        OPERATORS.BEACON_CLASSIFICATION_EQUALS,
        OPERATORS.BEACON_CLASSIFICATION_NOT_EQUALS
      ];
    case FILTER_TYPE.RECON_SCAN_TYPE:
      return [
        OPERATORS.RECON_SCAN_TYPE_EQUALS,
        OPERATORS.RECON_SCAN_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.SPOOFING_TYPE:
      return [
        OPERATORS.SPOOFING_TYPE_EQUALS,
        OPERATORS.SPOOFING_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.DISCO_TYPE:
      return [
        OPERATORS.DISCO_TYPE_EQUALS,
        OPERATORS.DISCO_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.DISCO_ANOMALY_TYPE:
      return [
        OPERATORS.DISCO_ANOMALY_TYPE_EQUALS,
        OPERATORS.DISCO_ANOMALY_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.ADVERTISEMENT_ANOMALY_TYPE:
      return [
        OPERATORS.ADVERTISEMENT_ANOMALY_TYPE_EQUALS,
        OPERATORS.ADVERTISEMENT_ANOMALY_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.BANDIT_SOURCE:
      return [
        OPERATORS.BANDIT_SOURCE_EQUALS,
        OPERATORS.BANDIT_SOURCE_NOT_EQUALS
      ];
    case FILTER_TYPE.ACCESS_POINT_FINGERPRINT:
      return [
        OPERATORS.EQUALS,
        OPERATORS.NOT_EQUALS
      ];
    case FILTER_TYPE.CHANNEL_SWITCH_FRAME_TYPE:
      return [
        OPERATORS.CHANNEL_SWITCH_FRAME_TYPE_EQUALS,
        OPERATORS.CHANNEL_SWITCH_FRAME_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.CHANNEL_SWITCH_ANOMALY:
      return [
        OPERATORS.CHANNEL_SWITCH_ANOMALY_CONTAINS,
        OPERATORS.CHANNEL_SWITCH_ANOMALY_NOT_CONTAINS,
        OPERATORS.IS_EMPTY,
        OPERATORS.IS_NOT_EMPTY
      ];
    case FILTER_TYPE.CHANNEL_SWITCH_OUTCOME:
      return [
        OPERATORS.CHANNEL_SWITCH_OUTCOME_EQUALS,
        OPERATORS.CHANNEL_SWITCH_OUTCOME_NOT_EQUALS,
        OPERATORS.IS_NULL,
        OPERATORS.IS_NOT_NULL
      ];
    case FILTER_TYPE.DHCP_SPOOFING_FINDING_TYPE:
      return [
        OPERATORS.DHCP_SPOOFING_FINDING_TYPE_EQUALS,
        OPERATORS.DHCP_SPOOFING_FINDING_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.DHCP_SPOOFING_PROTOCOL:
      return [
        OPERATORS.DHCP_SPOOFING_PROTOCOL_EQUALS,
        OPERATORS.DHCP_SPOOFING_PROTOCOL_NOT_EQUALS
      ];
    case FILTER_TYPE.RECON_TARGET_OUTCOME:
      return [
        OPERATORS.RECON_TARGET_OUTCOME_EQUALS,
        OPERATORS.RECON_TARGET_OUTCOME_NOT_EQUALS
      ];
    case FILTER_TYPE.ICMP_TYPE:
      return [
        OPERATORS.ICMP_TYPE_EQUALS,
        OPERATORS.ICMP_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.TRACEROUTE_PROTOCOL:
      return [
        OPERATORS.PROTOCOL_EQUALS,
        OPERATORS.PROTOCOL_NOT_EQUALS
      ];
    case FILTER_TYPE.ASSET_TAG:
      return [
        OPERATORS.ASSET_TAG_EQUALS,
        OPERATORS.ASSET_TAG_NOT_EQUALS
      ];
    case FILTER_TYPE.SEGMENT_KIND:
      return [
        OPERATORS.SEGMENT_KIND_EQUALS,
        OPERATORS.SEGMENT_KIND_NOT_EQUALS
      ];
    case FILTER_TYPE.VPN_TYPE:
      return [
        OPERATORS.VPN_TYPE_EQUALS,
        OPERATORS.VPN_TYPE_NOT_EQUALS
      ];
    case FILTER_TYPE.VNC_AUTHENTICATION:
      return [
        OPERATORS.VNC_AUTHENTICATION_EQUALS,
        OPERATORS.VNC_AUTHENTICATION_NOT_EQUALS
      ];
    case FILTER_TYPE.RDP_NEGOTIATION:
      return [
        OPERATORS.RDP_NEGOTIATION_EQUALS,
        OPERATORS.RDP_NEGOTIATION_NOT_EQUALS
      ];
    case FILTER_TYPE.REMOTE_ACCESS_AUTHENTICATION:
      return [
        OPERATORS.REMOTE_ACCESS_AUTHENTICATION_EQUALS,
        OPERATORS.REMOTE_ACCESS_AUTHENTICATION_NOT_EQUALS
      ];
    case FILTER_TYPE.SEGMENTATION_POLICY_STATUS:
      return [
        OPERATORS.SEGMENTATION_POLICY_STATUS_EQUALS,
        OPERATORS.SEGMENTATION_POLICY_STATUS_NOT_EQUALS
      ];
    case FILTER_TYPE.SEGMENTATION_FINDING_CLASS:
      return [
        OPERATORS.SEGMENTATION_FINDING_CLASS_EQUALS,
        OPERATORS.SEGMENTATION_FINDING_CLASS_NOT_EQUALS
      ];
    case FILTER_TYPE.SEGMENTATION_OUTCOME:
      return [
        OPERATORS.SEGMENTATION_OUTCOME_EQUALS,
        OPERATORS.SEGMENTATION_OUTCOME_NOT_EQUALS
      ];
    case FILTER_TYPE.SEGMENTATION_VERDICT:
      return [
        OPERATORS.SEGMENTATION_VERDICT_EQUALS,
        OPERATORS.SEGMENTATION_VERDICT_NOT_EQUALS
      ];
    default:
      return [];
  }
}

export const operatorByName = (name) => Object.values(OPERATORS).find((operator) => operator.name === name);

// The options a value is picked from, or null while they are still loading.
export const optionsOf = (operator, dynamicOptions) => {
  if (operator.dynamic_options) {
    return dynamicOptions && dynamicOptions[operator.dynamic_options] ? dynamicOptions[operator.dynamic_options] : null;
  }

  return operator.options ? operator.options : null;
}

// Validators of the operator have priority over validators of the type of the field.
export const isValidFilterValue = (type, operator, value) => {
  const validators = operator.validators && operator.validators.length > 0
      ? operator.validators : (type.validators || []);

  // The node reads numbers as whole numbers. A number input also lets "4e2" and "1.5" through.
  const number = operator.field_type === FIELD_TYPE.NUMBER || operator.field_type === FIELD_TYPE.NUMBER_POSITIVE;
  if (number && !/^-?\d+$/.test(String(value).trim())) {
    return false;
  }

  return validators.every((validator) => validator(value));
}

export const conditionOf = (fields, field, operator, value) => {
  const definition = fields[field];
  const trimmed = typeof value === "string" ? value.trim() : value;

  return {
    name: definition.title,
    field: field,
    operator: operator.name,
    sign: operator.sign,
    value: trimmed,
    transformed_value: definition.value_transform ? definition.value_transform(trimmed) : null
  };
}
