import React, {useContext, useEffect, useRef, useState} from 'react';
import AppliedFilterList from "./AppliedFilterList";
import FilterValueInput from "./FilterValueInput";
import validateStringNotEmpty from "./validators/StringNotEmptyValidator";
import validatePortNumberValid from "./validators/PortNumberValidator";
import validateDNSDataTypeValid from "./validators/DNSTypeValidator";
import validateCIDRValid from "./validators/CIDRValidator";
import {useNavigate} from "react-router-dom";
import validateIPAddressValid from "./validators/IPAddressValidator";
import validateMACAddressValid from "./validators/MACAddressValidator";
import validateNumber from "./validators/NumberValidator";
import {filtersToQueryParameters, queryParametersToFilters, sameFilter} from "./FilterQueryParameters";
import validateEnum from "./validators/EnumValidator";
import SaveFilterAsMonitorDialog from "./monitors/SaveFilterAsMonitorDialog";
import ApplyExistingMonitorDialog from "./monitors/ApplyExistingMonitorDialog";
import reconstructFromNodeData from "./FilterReconstructor";
import {TapContext} from "../../../App";
import Store from "../../../util/Store";
import useQuery from "../../../util/UseQuery";
import LoadingSpinner from "../../misc/LoadingSpinner";
import MonitorsService from "../../../services/MonitorsService";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import WithPermission from "../../misc/WithPermission";
import requiredUserPermissionForMonitorWriteAccess from "../../monitors/shared/MonitorUserPermission";
import {
  ALLOWED_COMPLETION_STATUS_VALUES, COMPLETION_STATUS_SELECT_OPTIONS,
} from "./validators/CompletionStatusValidator";
import {ACTIVE_STATUS_SELECT_OPTIONS, ALLOWED_ACTIVE_STATUS_VALUES} from "./validators/ActiveStatusValidator";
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
import useAssetTagOptions from "./useAssetTagOptions";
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
        (value) => validateEnum(
            ["ACTIVE", "ESTABLISHED", "SYNSENT", "SYNRECEIVED", "FINWAIT1", "FINWAIT2", "CLOSED",
              "CLOSEDNODE", "CLOSEDFIN", "CLOSEDRST", "CLOSEDTIMEOUT", "CLOSEDTIMEOUTNODE", "REFUSED"],
            value,
            true
        )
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

const monitorsService = new MonitorsService();

export default function Filters(props) {

  const [organizationId, tenantId] = useSelectedTenant();
  const navigate = useNavigate();
  const tapContext = useContext(TapContext);
  const urlQuery = useQuery();

  const fields = props.fields;
  const filters = props.filters ? props.filters : {};
  const setFilters = props.setFilters;

  const previousFiltersRef = useRef(null);

  const assetTagOptions = useAssetTagOptions(
    !!fields && Object.keys(fields).some((field) => fields[field].type === FILTER_TYPE.ASSET_TAG)
  );

  const hideAppliedFilters = props.hideAppliedFilters === undefined || props.hideAppliedFilters === null ? false : props.hideAppliedFilters;
  const preSelectedField = props.preSelectedField;
  const preSelectedValue = props.preSelectedValue;
  const preSelectedOperator = props.preSelectedOperator;
  const quickFilters = props.quickFilters;
  // An embedded instance, like one inside a form, keeps the page URL as it is.
  const embedded = Boolean(props.embedded);

  const onSaveAsMonitor = props.onSaveAsMonitor;
  const monitorType = props.monitorType;
  const onMonitorsReady = props.onMonitorsReady;
  const [showSaveAsMonitorDialog, setShowSaveAsMonitorDialog] = useState(false);
  const [showApplyExistingMonitorDialog, setShowApplyExistingMonitorDialog] = useState(false);
  const [showUrlAppliedFilterHint, setShowUrlAppliedFilterHint] = useState(false);

  const urlMonitor = urlQuery.get("monitor");
  const [urlRequestedMonitor, setUrlRequestedMonitor] = useState(urlMonitor);

  // Follow the URL parameter when navigation changes it while the page stays mounted.
  useEffect(() => {
    setUrlRequestedMonitor(urlMonitor);
  }, [urlMonitor]);
  const [appliedMonitor, setAppliedMonitor] = useState(null);
  const [showMonitorClearedHint, setShowMonitorClearedHint] = useState(false);

  const defaultOperator = OPERATORS.EQUALS;
  const defaultFilter = { name: "", field: "0", type: FILTER_TYPE.STRING, value_transform: null };

  const [selectionMade, setSelectionMade] = useState(false);
  const [selectedFilter, setSelectedFilter] = useState(defaultFilter);
  const [allowedOperators, setAllowedOperators] = useState([defaultOperator]);
  const [selectedOperator, setSelectedOperator] = useState(defaultOperator);
  const [filterValue, setFilterValue] = useState("");
  const [validatorsFailed, setValidatorsFailed] = useState(false);

  const onFilterSelected = (e) => {
    e.preventDefault();

    const selectedOption = e.target.options[e.target.selectedIndex];
    const filterOption = fields[selectedOption.value];

    if (filterOption) {
      changeFilter(filterOption.title, selectedOption.value, filterOption.type, filterOption.value_transform);
    } else {
      // The option dialog placeholder was selected again.
      changeFilter(defaultFilter.name, defaultFilter.field, defaultFilter.type, null);
    }
  }

  const changeFilter = (name, field, type, valueTransform) => {
    setFilterValue("");
    setSelectedFilter({ name: name, field: field, type: type, value_transform: valueTransform});

    if (field === "0") {
      // Reset.
      setSelectionMade(false);
      setSelectedOperator(defaultOperator);
    } else {
      setSelectionMade(true);
    }

    // Set options allowed by filter.
    if (fields[field]) {
      switch (fields[field].type) {
        case FILTER_TYPE.STRING:
        case FILTER_TYPE.DNS_TYPE:
        case FILTER_TYPE.L4_SESSION_STATE:
        case FILTER_TYPE.L4_SESSION_TYPE:
          setAllowedOperators([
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
          ]);
          break;
        case FILTER_TYPE.MAC_ADDRESS:
          setAllowedOperators([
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
          ]);
          break;
        case FILTER_TYPE.UUID:
          setAllowedOperators([
            OPERATORS.EQUALS,
            OPERATORS.NOT_EQUALS,
            OPERATORS.IS_NULL,
            OPERATORS.IS_NOT_NULL
          ]);
          break;
        case FILTER_TYPE.NUMERIC:
        case FILTER_TYPE.PORT_NUMBER:
          setAllowedOperators([
            OPERATORS.EQUALS_NUMERIC,
            OPERATORS.NOT_EQUALS_NUMERIC,
            OPERATORS.GREATER_THAN,
            OPERATORS.SMALLER_THAN,
            OPERATORS.IS_NULL,
            OPERATORS.IS_NOT_NULL
          ]);
          break;
        case FILTER_TYPE.BOOLEAN:
          setAllowedOperators([
            OPERATORS.BOOLEAN,
            OPERATORS.IS_NULL,
            OPERATORS.IS_NOT_NULL
          ]);
          break;
        case FILTER_TYPE.IP_ADDRESS:
          setAllowedOperators([
            OPERATORS.EQUALS,
            OPERATORS.NOT_EQUALS,
            OPERATORS.REGEX_MATCH,
            OPERATORS.NOT_REGEX_MATCH,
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
          ]);
          break;
        case FILTER_TYPE.STRING_ARRAY:
          setAllowedOperators([
              OPERATORS.CONTAINS,
              OPERATORS.NOT_CONTAINS,
              OPERATORS.IS_EMPTY,
              OPERATORS.IS_NOT_EMPTY
          ])
          break;
        case FILTER_TYPE.COMPLETION_STATUS:
          setAllowedOperators([
            OPERATORS.COMPLETION_STATUS_EQUALS,
            OPERATORS.COMPLETION_STATUS_NOT_EQUALS,
            OPERATORS.IS_NULL,
            OPERATORS.IS_NOT_NULL
          ])
          break;
        case FILTER_TYPE.ACTIVE_STATUS:
          setAllowedOperators([
            OPERATORS.ACTIVE_STATUS_EQUALS,
            OPERATORS.ACTIVE_STATUS_NOT_EQUALS,
            OPERATORS.IS_NULL,
            OPERATORS.IS_NOT_NULL
          ])
          break;
        case FILTER_TYPE.L4_CONNECTION_TYPE:
          setAllowedOperators([
            OPERATORS.L4_CONNECTION_TYPE_EQUALS,
            OPERATORS.L4_CONNECTION_TYPE_NOT_EQUALS,
            OPERATORS.IS_NULL,
            OPERATORS.IS_NOT_NULL
          ])
          break;
        case FILTER_TYPE.CONNECTION_STATUS:
          setAllowedOperators([
            OPERATORS.CONNECTION_STATUS_EQUALS,
            OPERATORS.CONNECTION_STATUS_NOT_EQUALS,
            OPERATORS.IS_NULL,
            OPERATORS.IS_NOT_NULL
          ])
          break;
        case FILTER_TYPE.TLS_VERSION:
          setAllowedOperators([
            OPERATORS.TLS_VERSION_EQUALS,
            OPERATORS.TLS_VERSION_NOT_EQUALS,
            OPERATORS.IS_NULL,
            OPERATORS.IS_NOT_NULL
          ])
          break;
        case FILTER_TYPE.ASSET_CHANGE_TYPE:
          setAllowedOperators([
            OPERATORS.ASSET_CHANGE_TYPE_EQUALS,
            OPERATORS.ASSET_CHANGE_TYPE_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.PUBLIC_KEY_ALGORITHM:
          setAllowedOperators([
            OPERATORS.PUBLIC_KEY_ALGORITHM_EQUALS,
            OPERATORS.PUBLIC_KEY_ALGORITHM_NOT_EQUALS,
            OPERATORS.IS_NULL,
            OPERATORS.IS_NOT_NULL
          ])
          break;
        case FILTER_TYPE.SIGNATURE_ALGORITHM:
          setAllowedOperators([
            OPERATORS.SIGNATURE_ALGORITHM_EQUALS,
            OPERATORS.SIGNATURE_ALGORITHM_NOT_EQUALS,
            OPERATORS.IS_NULL,
            OPERATORS.IS_NOT_NULL
          ])
          break;
        case FILTER_TYPE.CERTIFICATE_SOURCE:
          setAllowedOperators([
            OPERATORS.CERTIFICATE_SOURCE_EQUALS,
            OPERATORS.CERTIFICATE_SOURCE_NOT_EQUALS,
            OPERATORS.IS_NULL,
            OPERATORS.IS_NOT_NULL
          ])
          break;
        case FILTER_TYPE.TLS_ALERT:
          setAllowedOperators([
            OPERATORS.TLS_ALERT_CONTAINS,
            OPERATORS.TLS_ALERT_NOT_CONTAINS,
            OPERATORS.IS_EMPTY,
            OPERATORS.IS_NOT_EMPTY
          ])
          break;
        case FILTER_TYPE.ETHERNET_MONITOR_TYPE:
          setAllowedOperators([
            OPERATORS.ETHERNET_MONITOR_TYPE_EQUALS,
            OPERATORS.ETHERNET_MONITOR_TYPE_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.BEACON_TYPE:
          setAllowedOperators([
            OPERATORS.BEACON_TYPE_EQUALS,
            OPERATORS.BEACON_TYPE_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.BEACON_CLASSIFICATION:
          setAllowedOperators([
            OPERATORS.BEACON_CLASSIFICATION_EQUALS,
            OPERATORS.BEACON_CLASSIFICATION_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.RECON_SCAN_TYPE:
          setAllowedOperators([
            OPERATORS.RECON_SCAN_TYPE_EQUALS,
            OPERATORS.RECON_SCAN_TYPE_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.SPOOFING_TYPE:
          setAllowedOperators([
            OPERATORS.SPOOFING_TYPE_EQUALS,
            OPERATORS.SPOOFING_TYPE_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.DISCO_TYPE:
          setAllowedOperators([
            OPERATORS.DISCO_TYPE_EQUALS,
            OPERATORS.DISCO_TYPE_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.DISCO_ANOMALY_TYPE:
          setAllowedOperators([
            OPERATORS.DISCO_ANOMALY_TYPE_EQUALS,
            OPERATORS.DISCO_ANOMALY_TYPE_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.CHANNEL_SWITCH_FRAME_TYPE:
          setAllowedOperators([
            OPERATORS.CHANNEL_SWITCH_FRAME_TYPE_EQUALS,
            OPERATORS.CHANNEL_SWITCH_FRAME_TYPE_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.CHANNEL_SWITCH_ANOMALY:
          setAllowedOperators([
            OPERATORS.CHANNEL_SWITCH_ANOMALY_CONTAINS,
            OPERATORS.CHANNEL_SWITCH_ANOMALY_NOT_CONTAINS,
            OPERATORS.IS_EMPTY,
            OPERATORS.IS_NOT_EMPTY
          ])
          break;
        case FILTER_TYPE.CHANNEL_SWITCH_OUTCOME:
          setAllowedOperators([
            OPERATORS.CHANNEL_SWITCH_OUTCOME_EQUALS,
            OPERATORS.CHANNEL_SWITCH_OUTCOME_NOT_EQUALS,
            OPERATORS.IS_NULL,
            OPERATORS.IS_NOT_NULL
          ])
          break;
        case FILTER_TYPE.DHCP_SPOOFING_FINDING_TYPE:
          setAllowedOperators([
            OPERATORS.DHCP_SPOOFING_FINDING_TYPE_EQUALS,
            OPERATORS.DHCP_SPOOFING_FINDING_TYPE_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.DHCP_SPOOFING_PROTOCOL:
          setAllowedOperators([
            OPERATORS.DHCP_SPOOFING_PROTOCOL_EQUALS,
            OPERATORS.DHCP_SPOOFING_PROTOCOL_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.RECON_TARGET_OUTCOME:
          setAllowedOperators([
            OPERATORS.RECON_TARGET_OUTCOME_EQUALS,
            OPERATORS.RECON_TARGET_OUTCOME_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.ICMP_TYPE:
          setAllowedOperators([
            OPERATORS.ICMP_TYPE_EQUALS,
            OPERATORS.ICMP_TYPE_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.TRACEROUTE_PROTOCOL:
          setAllowedOperators([
            OPERATORS.PROTOCOL_EQUALS,
            OPERATORS.PROTOCOL_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.ASSET_TAG:
          setAllowedOperators([
            OPERATORS.ASSET_TAG_EQUALS,
            OPERATORS.ASSET_TAG_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.SEGMENT_KIND:
          setAllowedOperators([
            OPERATORS.SEGMENT_KIND_EQUALS,
            OPERATORS.SEGMENT_KIND_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.VPN_TYPE:
          setAllowedOperators([
            OPERATORS.VPN_TYPE_EQUALS,
            OPERATORS.VPN_TYPE_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.SEGMENTATION_POLICY_STATUS:
          setAllowedOperators([
            OPERATORS.SEGMENTATION_POLICY_STATUS_EQUALS,
            OPERATORS.SEGMENTATION_POLICY_STATUS_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.SEGMENTATION_FINDING_CLASS:
          setAllowedOperators([
            OPERATORS.SEGMENTATION_FINDING_CLASS_EQUALS,
            OPERATORS.SEGMENTATION_FINDING_CLASS_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.SEGMENTATION_OUTCOME:
          setAllowedOperators([
            OPERATORS.SEGMENTATION_OUTCOME_EQUALS,
            OPERATORS.SEGMENTATION_OUTCOME_NOT_EQUALS
          ])
          break;
        case FILTER_TYPE.SEGMENTATION_VERDICT:
          setAllowedOperators([
            OPERATORS.SEGMENTATION_VERDICT_EQUALS,
            OPERATORS.SEGMENTATION_VERDICT_NOT_EQUALS
          ])
          break;
      }
    }

    validate();
  }

  useEffect(() => {
    // Select the pre-selected operator if allowed, else the first allowed operator (after filter selection)
    if (allowedOperators.length > 0) {
      const preSelected = preSelectedOperator
          ? allowedOperators.find((operator) => operator.name === preSelectedOperator) : null;
      setSelectedOperator(preSelected ? preSelected : allowedOperators[0]);
    }
  }, [allowedOperators]);

  const onOperatorSelected = (e) => {
    e.preventDefault();

    const selectedOperator = OPERATORS[e.target.value.toUpperCase()];

    if (selectedOperator.no_value) {
      setFilterValue("");
    }

    setSelectedOperator(selectedOperator);
  }

  const onFilterValueChanged = (e) => {
    e.preventDefault();
    setFilterValue(e.target.value);
  }

  useEffect(() => {
    validate();
  }, [filterValue, selectedOperator]);

  useEffect(() => {
    if (preSelectedField && preSelectedValue != null) {
      changeFilter(fields[preSelectedField].title, preSelectedField, fields[preSelectedField].type, fields[preSelectedField].value_transform);
      setFilterValue(preSelectedValue);
    }
  }, [preSelectedField, preSelectedValue]);

  // Store filters in URL query param. The instance embedded in a quick filter dialog must not touch the page URL.
  useEffect(() => {
    if (preSelectedField || embedded) {
      return;
    }

    const queryParams = new URLSearchParams(window.location.search);
    const currentFilters = queryParams.get("filters");

    // Stringify the filters object for comparison
    const filtersString = JSON.stringify(filters);

    if (previousFiltersRef.current !== filtersString && !appliedMonitor) {
      previousFiltersRef.current = filtersString;
      if (currentFilters !== filtersString) {
        queryParams.set("filters", JSON.stringify(filtersToQueryParameters(filters)));
        navigate({ search: queryParams.toString() });
      }
    }
  }, [filters, navigate]);

  // Store monitor that was loaded by user in URL query param.
  useEffect(() => {
    if (appliedMonitor) {
      const queryParams = new URLSearchParams(window.location.search);
      queryParams.set("monitor", appliedMonitor.uuid);
      queryParams.delete("filters");
      navigate({ search: queryParams.toString() });
    }
  }, [appliedMonitor])

  // Load monitor that was requested via URL query param.
  useEffect(() => {
    if (!preSelectedField && !embedded && urlRequestedMonitor && (!appliedMonitor || urlRequestedMonitor !== appliedMonitor.uuid)) {
      monitorsService.findOne(urlRequestedMonitor, organizationId, tenantId, applyMonitor)
      setShowUrlAppliedFilterHint(true);
    } else {
      if (onMonitorsReady) {
        onMonitorsReady();
      }
    }
  }, [urlRequestedMonitor])

  const validate = () => {
    // Potential operator validators have priority over filter validators.
    let validators;
    if (selectedOperator.validators.length > 0) {
      validators = selectedOperator.validators;
    } else if (selectedFilter.type.validators.length > 0) {
      validators = selectedFilter.type.validators;
    } else {
      validators = null;
    }

    let failed = false;
    for (const validator of validators) {
      if (!validator(filterValue)) {
        failed = true;
        break;
      }
    }

    setValidatorsFailed(failed);
  }

  const onFilterAdded = (e) => {
    e.preventDefault();

    const addedFilter = {
      name: selectedFilter.name,
      field: selectedFilter.field,
      operator: selectedOperator.name,
      sign: selectedOperator.sign,
      value: (typeof filterValue === 'string' || filterValue instanceof String) ? filterValue.trim() : filterValue,
      transformed_value: selectedFilter.value_transform ? selectedFilter.value_transform(filterValue) : null
    }
    
    // Check if this filter already exists and do not add again if so.
    for (const filterName of Object.keys(filters)) {
      const filterList = filters[filterName];

      for (const existingFilter of filterList) {
        if (existingFilter.field === addedFilter.field
            && existingFilter.operator === addedFilter.operator
            && existingFilter.value === addedFilter.value) {
          return;
        }
      }
    }

    const newFilters = JSON.parse(JSON.stringify(filters)); // TODO wft (this is a way to make sure we create a completely new object so useState notices the change. Refactor all of this goddamn)
    if (filters[selectedFilter.field]) {
      // We already have a filter for this field. Add to list of filter values. (Will be OR-connected in backend)
      newFilters[selectedFilter.field].push(addedFilter);
    } else {
      // First filter for this field.
      newFilters[selectedFilter.field] = [addedFilter];
    }

    setFilters(newFilters);
    setFilterValue("");
  }

  const onFilterRemoved = (e, deleteFilter) => {
    e.preventDefault();

    const newFilters = {};

    // Add all existing filters except the one to be removed.
    for (const filterName of Object.keys(filters)) {
      const filterList = filters[filterName];

      for (const existingFilter of filterList) {
        if (existingFilter.field !== deleteFilter.field
            || existingFilter.operator !== deleteFilter.operator
            || existingFilter.value !== deleteFilter.value) {

          if (newFilters[filterName]) {
            newFilters[filterName].push(existingFilter);
          } else {
            newFilters[filterName] = [existingFilter];
          }
        }
      }
    }

    setFilters(newFilters);
  }

  const quickFilterActive = (quickFilter) => quickFilter.filters.every((wanted) => {
    return (filters[wanted.field] || []).some((existing) => sameFilter(existing, wanted));
  });

  const onQuickFilterSelected = (quickFilter) => {
    const wasActive = quickFilterActive(quickFilter);

    const replaced = quickFilters.filter(quickFilterActive).flatMap((active) => active.filters);
    const newFilters = {};
    Object.keys(filters).forEach((field) => {
      const kept = filters[field].filter((existing) => !replaced.some((r) => sameFilter(existing, r)));
      if (kept.length > 0) {
        newFilters[field] = kept;
      }
    });

    if (!wasActive) {
      const byField = {};
      quickFilter.filters.forEach((wanted) => {
        byField[wanted.field] = (byField[wanted.field] || []).concat([wanted]);
      });
      const added = queryParametersToFilters(JSON.stringify(byField), fields);

      Object.keys(added).forEach((field) => {
        const missing = added[field].filter((a) => !(newFilters[field] || []).some((existing) => sameFilter(existing, a)));
        newFilters[field] = (newFilters[field] || []).concat(missing);
      });
    }

    setFilters(newFilters);
  }

  const toggleSaveAsMonitor = () => {
    setShowSaveAsMonitorDialog(!showSaveAsMonitorDialog);
  }

  const toggleApplyExistingMonitor = () => {
    setShowApplyExistingMonitorDialog(!showApplyExistingMonitorDialog);
  }

  const applyExistingMonitorDialog = () => {
    if (!showApplyExistingMonitorDialog) {
      return null;
    }

    return <ApplyExistingMonitorDialog monitorType={monitorType}
                                       onApply={(monitor) => { applyMonitor(monitor); toggleApplyExistingMonitor(); }}
                                       onClose={toggleApplyExistingMonitor} />
  }

  const saveAsMonitorDialog = () => {
    if (!showSaveAsMonitorDialog) {
      return null;
    }

    return <SaveFilterAsMonitorDialog filters={filters}
                                      appliedMonitor={appliedMonitor}
                                      onClose={toggleSaveAsMonitor}
                                      onSave={onSaveAsMonitor}  />
  }

  const applyMonitor = (monitor) => {
    setFilters(reconstructFromNodeData(JSON.parse(monitor.filters), fields));

    let newTaps = monitor.taps;
    if (monitor.taps === null) {
      newTaps = "*";
    }

    Store.set("selected_taps", newTaps);
    tapContext.set(newTaps);

    setAppliedMonitor(monitor);
    if (onMonitorsReady) {
      onMonitorsReady();
    }
  }

  const clearMonitor = (e) => {
    e.preventDefault();

    setAppliedMonitor(null);
    setUrlRequestedMonitor(null);
    setFilters(null);

    const queryParams = new URLSearchParams(window.location.search);
    queryParams.delete("monitor");
    navigate({ search: queryParams.toString() });

    setShowMonitorClearedHint(true);
  }

  if (!preSelectedField && !embedded && (urlRequestedMonitor && !appliedMonitor)) {
    return (
      <LoadingSpinner/>
    )
  }

  return (
      <div className="filters">
        <div className="input-group">
          <select className="form-select form-select-sm" value={selectedFilter.field}
                  onChange={onFilterSelected}>
            <option value="0">Select a Field</option>

            {Object.keys(fields).map((field, i) => {
              return <option value={field} key={i}>{fields[field].title}</option>
            })}
          </select>

          <select className="form-select form-select-sm" value={selectedOperator.name}
                  onChange={onOperatorSelected} disabled={!selectionMade}>
            {Object.keys(allowedOperators).map((op, i) => {
              return <option value={allowedOperators[op].name} key={i}>{allowedOperators[op].sign}</option>
            })}
          </select>

          <FilterValueInput filterValue={filterValue}
                            operator={selectedOperator}
                            options={selectedOperator.dynamic_options === "asset_tags"
                              ? (assetTagOptions ? assetTagOptions : []) : undefined}
                            filterType={selectedFilter.type}
                            onChange={onFilterValueChanged}
                            disabled={!selectionMade || (selectionMade && selectedOperator.no_value)} />

          <button className="btn btn-primary" type="button"
                  disabled={validatorsFailed || selectedFilter.field === "0"}
                  onClick={onFilterAdded}>
            Add Filter
          </button>

          { quickFilters && quickFilters.length > 0 ?
            <>
              <button className="btn btn-outline-secondary dropdown-toggle" type="button"
                      data-bs-toggle="dropdown" aria-expanded="false">
                Quick Filters
              </button>
              <ul className="dropdown-menu dropdown-menu-end">
                {quickFilters.map((quickFilter) => (
                  <li key={quickFilter.title}>
                    <button className="dropdown-item d-flex align-items-center" type="button"
                            onClick={() => onQuickFilterSelected(quickFilter)}>
                      <span className="me-auto">{quickFilter.title}</span>
                      {quickFilterActive(quickFilter) ? <i className="fa-solid fa-check ms-3" /> : null}
                    </button>
                  </li>
                ))}
              </ul>
            </> : null }

          { onSaveAsMonitor && monitorType ?
            <>
              <WithPermission permission={requiredUserPermissionForMonitorWriteAccess(monitorType)}>
                <button className="btn btn-outline-secondary" type="button"
                        disabled={Object.keys(filters).length === 0}
                        onClick={toggleSaveAsMonitor}>
                  { appliedMonitor ? "Save Monitor" : "Save as new Monitor" }
                </button>
              </WithPermission>
              <button className="btn btn-outline-secondary" type="button" onClick={toggleApplyExistingMonitor}>
                Load Existing Monitor
              </button>

              {applyExistingMonitorDialog()}
              {saveAsMonitorDialog()}
            </> : null }
        </div>

        {!hideAppliedFilters && <AppliedFilterList filters={filters}
                                                   appliedMonitor={appliedMonitor}
                                                   onFilterRemoved={onFilterRemoved} />}


        { appliedMonitor ?
          <a href="#" className="btn btn-outline-secondary btn-sm mt-2" onClick={clearMonitor}>Clear Monitor</a> : null }
        { showMonitorClearedHint ?
          <div className="alert alert-info alert-dismissible mt-2 mb-0">
            Monitor cleared. Tap selection may have changed. Please verify.

            <button type="button" className="btn-close" onClick={(e) => {
              e.preventDefault();
              setShowMonitorClearedHint(false)
            }}></button>
          </div> : null}
        { (appliedMonitor && appliedMonitor.partial_data) ?
          <div className="alert alert-warning mt-2 mb-0">
            At least one tap of the loaded monitor is not accessible by you. You may see partial
            data. Please check the monitor configuration.
          </div> : null }

        { showUrlAppliedFilterHint ?
          <div className="alert alert-info alert-dismissible mt-2 mb-0">
            Monitor loaded. Tap selection may have changed. Please verify.

            <button type="button" className="btn-close" onClick={(e) => {
              e.preventDefault();
              setShowUrlAppliedFilterHint(false)
            }}></button>
          </div> : null}
      </div>
  )

}