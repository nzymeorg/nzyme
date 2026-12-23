import numeral from "numeral";

const countries = require("i18n-iso-countries");
countries.registerLocale(require("i18n-iso-countries/langs/en.json"));

export function countryName(code) {
  if (!code) {
    return null;
  }
  const name = countries.getName(code, "en", {select: "official"});
  return name ? name : code;
}

export function formatBytes(bytes) {
  if (bytes === null || bytes === undefined) {
    return "n/a";
  }

  return numeral(bytes).format("0.0b");
}

export function formatCount(count) {
  return numeral(count).format("0,0");
}

export const DIMENSION_TITLES = {
  TCP_STACK: "TCP Stack",
  TCP_FINGERPRINT: "TCP Fingerprint",
  TCP_SIGNATURE: "TCP Signature",
  TCP_FINGERPRINT_FORWARDED: "Forwarded TCP Fingerprint",
  TCP_SERVER_FINGERPRINT: "TCP Server Fingerprint",
  TCP_SERVER_SIGNATURE: "TCP Server Signature",
  SOURCE_PORT_RANGE: "Source Port Range",
  TCP_TIMESTAMP_RATE: "TCP Timestamp Rate (Hz)",
  IP_ID_BEHAVIOR: "IP ID Behavior",
  JA4: "JA4 (TLS Client)",
  DHCP_FINGERPRINT: "DHCP Fingerprint",
  DHCP_VENDOR_CLASS: "DHCP Vendor Class",
  DHCP_PARAMETER_REQUEST_LIST: "DHCP Parameter Request List",
  DHCP_CLIENT_IDENTIFIER: "DHCP Client Identifier",
  DHCP6_FINGERPRINT: "DHCPv6 Fingerprint",
  DHCP6_CLIENT_DUID: "DHCPv6 Client DUID",
  NTP_CLIENT_VERSION: "NTP Client Version",
  TLS_VERSION: "TLS Version",
  PROTOCOL_CLIENT: "Protocol (as Client)",
  PROTOCOL_SERVER: "Protocol (as Server)",
  INBOUND_PORT: "Inbound Port",
  INBOUND_PORT_PROTOCOL: "Protocol on Inbound Port",
  EXTERNAL_ASN: "External Network",
  EXTERNAL_COUNTRY: "External Country",
  GATEWAY_MAC: "Gateway",
  DHCP_SERVER: "DHCP Server",
  DNS_SERVER: "DNS Server",
  NTP_SERVER: "NTP Server",
  ROLE: "Role",
  NAME_RESOLUTION_PROTOCOL: "Name Resolution Protocol",
  WATCHED_DOMAIN: "Contacted Domain",
  SSH_CLIENT_SOFTWARE: "SSH Client Software",
  SSH_SERVER_SOFTWARE: "SSH Server Software",
  RTSP_SERVER: "RTSP Server",
  TLS_CERTIFICATE_SUBJECT: "Served TLS Certificate",
  MDNS_SERVICE: "mDNS Service",
  TAP: "Tap"
}

export function dimensionTitle(dimension) {
  return DIMENSION_TITLES[dimension] ? DIMENSION_TITLES[dimension] : dimension;
}

export const ROLE_TITLES = {
  GATEWAY: "Gateway",
  DHCP_SERVER: "DHCP Server",
  DNS_SERVER: "DNS Server",
  NTP_SERVER: "NTP Server",
  NAME_RESOLUTION_RESPONDER: "Name Resolution Responder",
  SSH_SERVER: "SSH Server",
  VNC_SERVER: "VNC Server",
  RDP_SERVER: "RDP Server",
  TELNET_SERVER: "Telnet Server",
  RLOGIN_SERVER: "rlogin Server",
  WINRM_SERVER: "WinRM Server",
  IPMI_CONTROLLER: "IPMI Controller",
  TLS_SERVER: "TLS Server",
  HTTP_SERVER: "HTTP Server",
  SOCKS_SERVER: "SOCKS Server",
  RTSP_SERVER: "RTSP Server",
  VPN_SERVER: "VPN Server"
}

export function roleTitle(role) {
  return ROLE_TITLES[role] ? ROLE_TITLES[role] : role;
}

const ATTRIBUTE_CHANGES = {
  TCP_STACK: { action: "New TCP stack", explanation: () => "The asset's TCP stack opened connections in a way not seen from it before, which can mean a different operating system or a changed network stack." },
  TCP_FINGERPRINT: { action: "New TCP fingerprint", explanation: () => "The asset's TCP stack presented a fingerprint not seen from it before. A fingerprint includes the MSS and window scale, which follow the link the asset is on, so a new fingerprint with the same stack usually means a different link." },
  TCP_SIGNATURE: { action: "New TCP signature", explanation: () => "The asset's TCP stack presented a signature not seen from it before. Signatures include the window size and TOS, which applications can change." },
  TCP_FINGERPRINT_FORWARDED: { action: "New forwarded TCP fingerprint", explanation: () => "The asset forwarded SYNs of a stack it had not forwarded before. The stack sits behind the asset, which acts as a router, NAT or hotspot." },
  TCP_SERVER_FINGERPRINT: { action: "New TCP server fingerprint", explanation: () => "The asset answered connections with a SYN-ACK fingerprint not seen from it before." },
  TCP_SERVER_SIGNATURE: { action: "New TCP server signature", explanation: () => "The asset answered connections with a SYN-ACK signature not seen from it before." },
  SOURCE_PORT_RANGE: { action: "New source port range", explanation: () => "The asset started picking client ports from a range it had not used before, which stacks usually do not change." },
  TCP_TIMESTAMP_RATE: { action: "New TCP timestamp rate", explanation: () => "The asset's TCP timestamp clock ticked at a rate not measured from it before." },
  IP_ID_BEHAVIOR: { action: "New IP ID behavior", explanation: () => "The asset started picking IP identification values in a way not seen from it before." },
  DHCP_PARAMETER_REQUEST_LIST: { action: "New DHCP parameter request list", explanation: () => "The asset requested a set of DHCP options not seen from it before, which usually means a different DHCP client." },
  DHCP_CLIENT_IDENTIFIER: { action: "New DHCP client identifier", explanation: () => "The asset identified itself to DHCP servers with a client identifier not seen from it before." },
  DHCP6_FINGERPRINT: { action: "New DHCPv6 fingerprint", explanation: () => "The asset sent DHCPv6 requests with an option fingerprint not seen from it before." },
  DHCP6_CLIENT_DUID: { action: "New DHCPv6 client DUID", explanation: () => "The asset identified itself to DHCPv6 servers with a DUID not seen from it before, which usually means a different or reinstalled operating system." },
  JA4: { action: "New TLS client fingerprint", explanation: () => "The asset's TLS client presented a JA4 fingerprint not seen from it before, which usually means different client software." },
  DHCP_FINGERPRINT: { action: "New DHCP fingerprint", explanation: () => "The asset sent DHCP requests with an option fingerprint not seen from it before." },
  DHCP_VENDOR_CLASS: { action: "New DHCP vendor class", explanation: () => "The asset identified itself to DHCP servers with a vendor class not seen from it before." },
  NTP_CLIENT_VERSION: { action: "New NTP client version", explanation: () => "The asset sent NTP requests with a client version not seen from it before." },
  TLS_VERSION: { action: "New TLS version", explanation: () => "The asset negotiated a TLS version it had not used before." },
  PROTOCOL_CLIENT: { action: "New client protocol", explanation: (v) => "The asset initiated " + v + " sessions for the first time." },
  PROTOCOL_SERVER: { action: "New server protocol", explanation: (v) => "The asset served " + v + " sessions for the first time." },
  INBOUND_PORT: { action: "New inbound port", explanation: () => "The asset accepted sessions on this port for the first time. This is a port it listens on, not a port it connected to." },
  INBOUND_PORT_PROTOCOL: { action: "New protocol on inbound port", explanation: () => "The asset served this protocol on this port for the first time." },
  EXTERNAL_ASN: { action: "New external network", explanation: () => "The asset exchanged traffic with this autonomous system for the first time." },
  EXTERNAL_COUNTRY: { action: "New external country", explanation: () => "The asset exchanged traffic with addresses in this country for the first time." },
  GATEWAY_MAC: { action: "New gateway", explanation: () => "The asset started sending traffic through this gateway." },
  DHCP_SERVER: { action: "New DHCP server", explanation: () => "The asset obtained a lease from this DHCP server for the first time." },
  DNS_SERVER: { action: "New DNS server", explanation: () => "The asset started sending DNS queries to this server." },
  NTP_SERVER: { action: "New NTP server", explanation: () => "The asset started synchronizing its clock with this server." },
  ROLE: { action: "New role", explanation: () => "The asset was observed on the server side of the protocol behind this role for the first time." },
  NAME_RESOLUTION_PROTOCOL: { action: "New name resolution protocol", explanation: (v) => "The asset answered " + v + " queries for the first time." },
  WATCHED_DOMAIN: { action: "New contacted domain", explanation: () => "The asset asked for this domain by DNS or named it in a TLS handshake for the first time. Only domains that device definitions look for are recorded." },
  SSH_CLIENT_SOFTWARE: { action: "New SSH client software", explanation: () => "The asset opened SSH sessions with client software not seen from it before." },
  SSH_SERVER_SOFTWARE: { action: "New SSH server software", explanation: () => "The asset answered SSH sessions with server software not seen from it before." },
  RTSP_SERVER: { action: "New RTSP server", explanation: () => "The asset answered RTSP requests with server software not seen from it before." },
  TLS_CERTIFICATE_SUBJECT: { action: "New served TLS certificate", explanation: () => "The asset served a TLS certificate with a subject not seen from it before." },
  MDNS_SERVICE: { action: "New mDNS service", explanation: () => "The asset announced this service by mDNS for the first time." },
  TAP: { action: "New tap", explanation: () => "This tap observed the asset for the first time." }
}

const RECOGNITION_END_REASONS = {
  EVIDENCE: { title: "No longer supported by evidence", explanation: "The evidence no longer supports this device." },
  DISABLED: { title: "Definition or category switched off", explanation: "The definition or its category was switched off." },
  EXCLUDED: { title: "Excluded", explanation: "An exclusion keeps the asset from being recognized as this device." },
  MORE_SPECIFIC: { title: "Replaced by a more specific device", explanation: "The asset was recognized as a more specific device." },
  DEFINITION_REMOVED: { title: "Definition removed", explanation: "The definition was removed from the device definitions." },
  DEFINITIONS_UNAVAILABLE: { title: "Definitions no longer available", explanation: "Device definitions were no longer available on the node." }
}

export function recognitionEndReasonTitle(reason) {
  return RECOGNITION_END_REASONS[reason] ? RECOGNITION_END_REASONS[reason].title : reason;
}

export function timelineKindTitle(kind) {
  if (kind.startsWith("ATTRIBUTE:")) {
    const dimension = kind.substring("ATTRIBUTE:".length);
    return DIMENSION_TITLES[dimension] ? DIMENSION_TITLES[dimension] : dimension;
  }

  switch (kind) {
    case "ASSET_FIRST_SEEN": return "First Seen";
    case "HOSTNAME": return "Hostname";
    case "IP_ADDRESS": return "IP Address";
    case "ALERT": return "Alert";
    case "RECOGNIZED": return "Device Recognized";
    case "RECOGNITION_ENDED": return "Device Recognition Ended";
    default: return kind;
  }
}

export function timelineKindOf(event) {
  return event.type === "ATTRIBUTE" ? "ATTRIBUTE:" + event.detail : event.type;
}

export function describeChange(type, value, detail) {
  switch (type) {
    case "ASSET_FIRST_SEEN":
      return { action: "First seen", value: null, machineData: false, explanation: "The asset appeared on the network for the first time." };
    case "HOSTNAME":
      return { action: "New hostname", value: value, machineData: true, explanation: "The asset was seen under a hostname it had not used before, learned via " + detail + "." };
    case "IP_ADDRESS":
      return { action: "New IP address", value: value, machineData: true, explanation: "The asset used an IP address it had not used before, learned via " + detail + "." };
    case "ALERT":
      return { action: "Alert", value: value ? value.replace(/_/g, " ") : null, machineData: false, explanation: "A detection alert involved this asset." };
    case "RECOGNIZED":
      return { action: "Recognized as", value: value, machineData: false, explanation: detail ? "The device belongs to the category " + detail + "." : null };
    case "RECOGNITION_ENDED":
      return { action: "No longer recognized as", value: value, machineData: false, explanation: RECOGNITION_END_REASONS[detail] ? RECOGNITION_END_REASONS[detail].explanation : null };
    case "ATTRIBUTE": {
      const change = ATTRIBUTE_CHANGES[detail];
      if (!change) {
        return { action: detail ? "New " + dimensionTitle(detail).toLowerCase() : "New attribute", value: value, machineData: true, explanation: null };
      }
      const shown = detail === "ROLE" ? roleTitle(value) : value;
      return { action: change.action, value: shown, machineData: detail !== "ROLE", explanation: change.explanation(shown) };
    }
    default:
      return { action: type, value: value, machineData: false, explanation: null };
  }
}

export const RISK_SIGNALS = {
  PLAINTEXT_HTTP: { title: "Plaintext HTTP", description: "Initiated unencrypted HTTP sessions." },
  PLAINTEXT_RTSP: { title: "Plaintext RTSP", description: "Initiated unencrypted RTSP streaming sessions." },
  LEGACY_TLS: { title: "Legacy TLS", description: "Negotiated TLS versions that are no longer considered secure." },
  SELF_SIGNED_TLS_SERVERS: { title: "Self-Signed TLS Servers", description: "Connected to TLS servers presenting self-signed certificates. Only visible for TLS 1.2 and older, because TLS 1.3 encrypts certificates." },
  UNTRUSTED_TLS_CHAINS: { title: "Untrusted TLS Chains", description: "Connected to TLS servers with certificate chains that failed validation. Only visible for TLS 1.2 and older, because TLS 1.3 encrypts certificates." },
  INBOUND_EXTERNAL_SESSIONS: { title: "Inbound from the Internet", description: "Accepted sessions that were started by addresses outside the local network." },
  DNS_TUNNEL: { title: "DNS Tunnel", description: "DNS tunneling detected from this asset." },
  ICMP_TUNNEL: { title: "ICMP Tunnel", description: "ICMP tunneling detected from this asset." },
  BEACON_MALICIOUS: { title: "Malicious Beacon", description: "Source of a beacon classified as malicious." },
  BEACON_SUSPICIOUS: { title: "Suspicious Beacon", description: "Source of a beacon classified as suspicious." },
  BEACON_UNCLASSIFIED: { title: "Unclassified Beacon", description: "Source of a beacon that has not been classified yet." },
  RECON_SCANNER: { title: "Network Scanner", description: "Performed network scans." },
  ICMP_REDIRECT_SENDER: { title: "ICMP Redirect Sender", description: "Sent ICMP redirects to other hosts." },
  TRACEROUTE_SOURCE: { title: "Traceroute Source", description: "Performed traceroutes." },
  SPOOFING_ARP_ACTOR: { title: "ARP or NDP Spoofer", description: "Detected as the source of ARP or NDP poisoning." },
  SPOOFING_DHCP_ACTOR: { title: "Rogue DHCP Server or Router", description: "Detected as a rogue or misbehaving DHCP server or IPv6 router." },
  SPOOFING_DNS_ACTOR: { title: "DNS Spoofer", description: "Detected as the source of forged DNS responses." },
  SPOOFING_NAME_RESOLUTION_ACTOR: { title: "Name Resolution Poisoner", description: "Detected as the source of name resolution poisoning." },
  ACTIVE_ALERTS: { title: "Active Alerts", description: "Involved in alerts that are currently active." },
  RANDOMIZED_MAC: { title: "Randomized MAC Address", description: "The MAC address is locally administered, which usually means randomization. Identity may change." },
  NO_CONTEXT: { title: "No Context", description: "No MAC address context exists. This asset is not described or approved by an analyst." }
}

export function riskSignalTitle(signal) {
  return RISK_SIGNALS[signal] ? RISK_SIGNALS[signal].title : signal;
}

export function riskSignalDescription(signal) {
  return RISK_SIGNALS[signal] ? RISK_SIGNALS[signal].description : null;
}

export function severityBadgeClass(severity) {
  switch (severity) {
    case "CRITICAL": return "bg-danger";
    case "WARNING": return "bg-warning text-dark";
    default: return "bg-info text-dark";
  }
}

export const FINDING_TITLES = {
  IDENTITY_DUPLICATE_MAC: "Duplicate MAC Address",
  IDENTITY_CHANGE: "Identity Changes",
  IDENTITY_MAC_CHANGE: "MAC Address Changes",
  RECON_SCAN: "Network Scans",
  BEACON_UNKNOWN: "Beacons (Unclassified)",
  BEACON_BENIGN: "Beacons (Benign)",
  BEACON_SUSPICIOUS: "Beacons (Suspicious)",
  BEACON_MALICIOUS: "Beacons (Malicious)",
  DNS_TUNNEL: "DNS Tunnels",
  ICMP_TUNNEL: "ICMP Tunnels",
  ICMP_TRACEROUTE: "Traceroutes",
  ICMP_REDIRECT: "ICMP Redirects",
  SPOOFING_ARP: "ARP and NDP Spoofing",
  SPOOFING_DHCP: "DHCP and Router Spoofing",
  SPOOFING_DNS: "DNS Spoofing",
  SPOOFING_NAME_RESOLUTION: "Name Resolution Spoofing"
}

export function findingTitle(type) {
  return FINDING_TITLES[type] ? FINDING_TITLES[type] : type;
}

export const EXCLUSION_TITLES = {
  DHCP_FINGERPRINT: "DHCP Fingerprint",
  ASSET_IDENTITY: "Asset Identity",
  DEVICE_RECOGNITION: "Device Recognition",
  SPOOFING: "Spoofing",
  BEACON: "Beacons",
  ICMP: "ICMP",
  RECON: "Recon",
  DNS_TUNNEL: "DNS Tunnels"
}

export function exclusionTitle(type) {
  return EXCLUSION_TITLES[type] ? EXCLUSION_TITLES[type] : type;
}

// Role in an alert or finding, not the network role of roleTitle().
export function alertRoleTitle(role) {
  switch (role) {
    case "ACTOR": return "Actor";
    case "VICTIM": return "Victim";
    case "SUBJECT": return "Subject";
    case "ACTOR_AND_VICTIM": return "Actor and Victim";
    default: return "Subject";
  }
}

export function sortRows(rows, column, direction, accessors) {
  const accessor = accessors[column];
  if (!accessor) {
    return rows;
  }

  const sign = direction === "ASC" ? 1 : -1;
  return [...rows].sort((a, b) => {
    const va = accessor(a);
    const vb = accessor(b);
    const emptyA = va === null || va === undefined || va === "";
    const emptyB = vb === null || vb === undefined || vb === "";
    if (emptyA) return emptyB ? 0 : 1;
    if (emptyB) return -1;
    if (typeof va === "number" && typeof vb === "number") return sign * (va - vb);
    return sign * String(va).localeCompare(String(vb), undefined, {numeric: true, sensitivity: "base"});
  });
}

export function macFilter(field, mac) {
  const filters = {};
  filters[field] = [{ field: field, operator: "equals", value: mac }];
  return filters;
}

export function filteredLink(route, filters) {
  return route + "?filters=" + encodeURIComponent(JSON.stringify(filters));
}

export const UNRESOLVED_EXTERNAL_LABEL = "Internet (unresolved)";

export function isUnresolvedExternal(edge) {
  return edge.peer_type === "EXTERNAL" && !edge.peer_asn_number && !edge.peer_country_code;
}

export function externalPeerLabel(edge) {
  if (edge.peer_asn_name) {
    return edge.peer_asn_name;
  }
  if (edge.peer_asn_number) {
    return "AS" + edge.peer_asn_number;
  }
  if (edge.peer_country_code) {
    return edge.peer_country_code;
  }
  return UNRESOLVED_EXTERNAL_LABEL;
}
