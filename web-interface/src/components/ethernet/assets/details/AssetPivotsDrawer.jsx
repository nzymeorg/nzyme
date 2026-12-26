import React from "react";
import PivotsDrawer from "../../../shared/PivotsDrawer";
import ApiRoutes from "../../../../util/ApiRoutes";
import {filteredLink, macFilter} from "./AssetProfileHelpers";
import {REMOTE_ACCESS_PROTOCOLS} from "../../remote/protocols/RemoteAccessProtocols";

const pivotGroups = (mac) => [
  {
    title: "Sessions",
    links: [
      {title: "Outbound TCP/UDP Sessions", to: filteredLink(ApiRoutes.ETHERNET.L4.SESSIONS, macFilter("source_mac", mac))},
      {title: "Inbound TCP/UDP Sessions", to: filteredLink(ApiRoutes.ETHERNET.L4.SESSIONS, macFilter("destination_mac", mac))},
      {title: "TLS Sessions as Client", to: filteredLink(ApiRoutes.ETHERNET.TLS.SESSIONS.INDEX, macFilter("client_mac", mac))},
      {title: "TLS Sessions as Server", to: filteredLink(ApiRoutes.ETHERNET.TLS.SESSIONS.INDEX, macFilter("server_mac", mac))},
      {title: "ICMP Traffic", to: filteredLink(ApiRoutes.ETHERNET.ICMP.OVERVIEW, macFilter("source_mac", mac))}
    ]
  },
  {
    title: "Infrastructure Protocols",
    links: [
      {title: "DNS Queries", to: filteredLink(ApiRoutes.ETHERNET.DNS.TRANSACTION_LOGS, macFilter("client_mac", mac))},
      {title: "DNS Responses Served", to: filteredLink(ApiRoutes.ETHERNET.DNS.TRANSACTION_LOGS, macFilter("server_mac", mac))},
      {title: "DHCP Transactions", to: filteredLink(ApiRoutes.ETHERNET.ASSETS.DHCP.INDEX, macFilter("client_mac", mac))},
      {title: "ARP Packets Sent", to: filteredLink(ApiRoutes.ETHERNET.ASSETS.ARP.INDEX, macFilter("arp_sender_mac", mac))},
      {title: "NDP Messages Sent", to: filteredLink(ApiRoutes.ETHERNET.ASSETS.NDP.INDEX, macFilter("source_mac", mac))},
      {title: "Router Advertisements Sent", to: filteredLink(ApiRoutes.ETHERNET.ASSETS.NDP.ROUTER_ADVERTISEMENTS, macFilter("source_mac", mac))},
      {title: "NTP Requests", to: filteredLink(ApiRoutes.ETHERNET.TIME.NTP.INDEX, macFilter("client_mac", mac))},
      {title: "NTP Responses Served", to: filteredLink(ApiRoutes.ETHERNET.TIME.NTP.INDEX, macFilter("server_mac", mac))}
    ]
  },
  {
    title: "Remote Access",
    links: [
      {title: "Outbound SSH Sessions", to: filteredLink(ApiRoutes.ETHERNET.REMOTE.SSH.INDEX, macFilter("client_mac", mac))},
      {title: "Inbound SSH Sessions", to: filteredLink(ApiRoutes.ETHERNET.REMOTE.SSH.INDEX, macFilter("server_mac", mac))},
      {title: "Outbound VNC Sessions", to: filteredLink(ApiRoutes.ETHERNET.REMOTE.VNC.INDEX, macFilter("client_mac", mac))},
      {title: "Inbound VNC Sessions", to: filteredLink(ApiRoutes.ETHERNET.REMOTE.VNC.INDEX, macFilter("server_mac", mac))},
      {title: "Outbound RDP Sessions", to: filteredLink(ApiRoutes.ETHERNET.REMOTE.RDP.INDEX, macFilter("client_mac", mac))},
      {title: "Inbound RDP Sessions", to: filteredLink(ApiRoutes.ETHERNET.REMOTE.RDP.INDEX, macFilter("server_mac", mac))},
      ...REMOTE_ACCESS_PROTOCOLS.flatMap((protocol) => [
        {title: "Outbound " + protocol.title + " Sessions", to: filteredLink(ApiRoutes.ETHERNET.REMOTE.PROTOCOL.INDEX(protocol.id), macFilter("client_mac", mac))},
        {title: "Inbound " + protocol.title + " Sessions", to: filteredLink(ApiRoutes.ETHERNET.REMOTE.PROTOCOL.INDEX(protocol.id), macFilter("server_mac", mac))}
      ]),
      {title: "SNMP as Manager", to: filteredLink(ApiRoutes.ETHERNET.REMOTE.SNMP.INDEX, macFilter("manager_mac", mac))},
      {title: "SNMP as Agent", to: filteredLink(ApiRoutes.ETHERNET.REMOTE.SNMP.INDEX, macFilter("agent_mac", mac))}
    ]
  },
  {
    title: "Tunnels and Streams",
    links: [
      {title: "Outbound SOCKS Tunnels", to: filteredLink(ApiRoutes.ETHERNET.TUNNELS.SOCKS.INDEX, macFilter("client_mac", mac))},
      {title: "Inbound SOCKS Tunnels", to: filteredLink(ApiRoutes.ETHERNET.TUNNELS.SOCKS.INDEX, macFilter("server_mac", mac))},
      {title: "Outbound VPN Connections", to: filteredLink(ApiRoutes.ETHERNET.TUNNELS.VPN.INDEX, macFilter("client_mac", mac))},
      {title: "Inbound VPN Connections", to: filteredLink(ApiRoutes.ETHERNET.TUNNELS.VPN.INDEX, macFilter("server_mac", mac))},
      {title: "Outbound IPv6 Transition Tunnels", to: filteredLink(ApiRoutes.ETHERNET.TUNNELS.IPV6_TRANSITION.INDEX, macFilter("client_mac", mac))},
      {title: "Inbound IPv6 Transition Tunnels", to: filteredLink(ApiRoutes.ETHERNET.TUNNELS.IPV6_TRANSITION.INDEX, macFilter("server_mac", mac))},
      {title: "RTSP Streams", to: filteredLink(ApiRoutes.ETHERNET.STREAMS.RTSP.INDEX, macFilter("stream_source_mac", mac))},
      {title: "WebRTC Sessions", to: filteredLink(ApiRoutes.ETHERNET.STREAMS.WEBRTC.INDEX, macFilter("source_mac", mac))},
      {title: "STUN Connections", to: filteredLink(ApiRoutes.ETHERNET.NAT.TRAVERSAL.STUN_CONNECTIONS.INDEX, macFilter("source_mac", mac))}
    ]
  },
  {
    title: "Detections",
    links: [
      {title: "Alerts", to: filteredLink(ApiRoutes.ALERTS.INDEX, macFilter("attribute", mac))},
      {title: "Network Scans", to: filteredLink(ApiRoutes.ETHERNET.RECON.SCANS.INDEX, macFilter("source_mac", mac))},
      {title: "DNS Tunnels", to: filteredLink(ApiRoutes.ETHERNET.DNS.TUNNELS.INDEX, macFilter("client_mac", mac))},
      {title: "ICMP Tunnels", to: filteredLink(ApiRoutes.ETHERNET.ICMP.TUNNELS.INDEX, macFilter("source_mac", mac))},
      {title: "Traceroutes", to: filteredLink(ApiRoutes.ETHERNET.ICMP.TRACEROUTES.INDEX, macFilter("source_mac", mac))},
      {title: "ARP and NDP Spoofing", to: filteredLink(ApiRoutes.ETHERNET.SPOOFING.ARP.INDEX, macFilter("spoofer_mac", mac))},
      {title: "DNS Spoofing", to: filteredLink(ApiRoutes.ETHERNET.SPOOFING.DNS.INDEX, macFilter("spoofer_mac", mac))},
      {title: "Name Resolution Spoofing", to: filteredLink(ApiRoutes.ETHERNET.SPOOFING.NAME_RESOLUTION.INDEX, macFilter("responder_mac", mac))},
      {title: "Beacons", to: ApiRoutes.ETHERNET.BEACONS.INDEX}
    ]
  }
];

export default function AssetPivotsDrawer({asset}) {

  return <PivotsDrawer groups={pivotGroups(asset.mac.address)}
                       title="Pivot: protocol pages pre-filtered to this asset" />

}
