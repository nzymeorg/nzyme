import {FILTER_TYPE} from "../../../shared/filtering/Filters";

export const RDP_FILTER_FIELDS = {
  session_key: { title: "Session ID", type: FILTER_TYPE.STRING },
  client_address: { title: "Client IP Address", type: FILTER_TYPE.IP_ADDRESS },
  client_mac: { title: "Client MAC Address", type: FILTER_TYPE.MAC_ADDRESS },
  client_tag: { title: "Client Asset Tag", type: FILTER_TYPE.ASSET_TAG },
  client_name: { title: "Client Name", type: FILTER_TYPE.STRING },
  client_build: { title: "Client Build", type: FILTER_TYPE.NUMERIC },
  keyboard_layout: { title: "Keyboard Layout", type: FILTER_TYPE.NUMERIC },
  cookie: { title: "Cookie", type: FILTER_TYPE.STRING },
  routing_token: { title: "Routing Token", type: FILTER_TYPE.STRING },
  server_address: { title: "Server IP Address", type: FILTER_TYPE.IP_ADDRESS },
  server_port: { title: "Server Port", type: FILTER_TYPE.PORT_NUMBER },
  server_mac: { title: "Server MAC Address", type: FILTER_TYPE.MAC_ADDRESS },
  server_tag: { title: "Server Asset Tag", type: FILTER_TYPE.ASSET_TAG },
  requested_protocols: { title: "Requested Security Protocols", type: FILTER_TYPE.STRING_ARRAY },
  client_flags: { title: "Client Flags", type: FILTER_TYPE.STRING_ARRAY },
  negotiation: { title: "Negotiation", type: FILTER_TYPE.RDP_NEGOTIATION },
  security_protocol: { title: "Security Protocol", type: FILTER_TYPE.STRING },
  negotiation_failure: { title: "Negotiation Failure", type: FILTER_TYPE.STRING },
  correlation_id: { title: "Correlation ID", type: FILTER_TYPE.STRING },
  udp_transport: { title: "UDP Transport", type: FILTER_TYPE.STRING },
  udp_bytes_count: { title: "UDP Bytes", type: FILTER_TYPE.NUMERIC },
  connection_status: { title: "Status", type: FILTER_TYPE.CONNECTION_STATUS },
  bytes_count: { title: "Bytes", type: FILTER_TYPE.NUMERIC },
  duration: { title: "Duration (ms)", type: FILTER_TYPE.NUMERIC }
}
