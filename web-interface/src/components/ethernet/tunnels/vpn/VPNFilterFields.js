import {FILTER_TYPE} from "../../../shared/filtering/Filters";

export const VPN_FILTER_FIELDS = {
  session_key: { title: "Tunnel ID", type: FILTER_TYPE.STRING },
  client_address: { title: "Client IP Address", type: FILTER_TYPE.IP_ADDRESS, aggregated: true },
  client_mac: { title: "Client MAC Address", type: FILTER_TYPE.STRING, aggregated: true },
  client_tag: { title: "Client Asset Tag", type: FILTER_TYPE.ASSET_TAG, aggregated: true },
  server_address: { title: "Server IP Address", type: FILTER_TYPE.IP_ADDRESS, aggregated: true },
  server_mac: { title: "Server MAC Address", type: FILTER_TYPE.STRING, aggregated: true },
  server_tag: { title: "Server Asset Tag", type: FILTER_TYPE.ASSET_TAG, aggregated: true },
  server_port: { title: "Server Port", type: FILTER_TYPE.NUMERIC, aggregated: true },
  type: { title: "VPN Type", type: FILTER_TYPE.VPN_TYPE },
  provider: { title: "Provider", type: FILTER_TYPE.STRING },
  server_name: { title: "Server Name", type: FILTER_TYPE.STRING },
  transport: { title: "Transport", type: FILTER_TYPE.STRING },
  handshake_status: { title: "Handshake Status", type: FILTER_TYPE.STRING },
  status: { title: "Status", type: FILTER_TYPE.STRING },
  message_types: { title: "Message Types", type: FILTER_TYPE.STRING },
  tunneled_bytes: { title: "Tunneled Bytes", type: FILTER_TYPE.NUMERIC, aggregated: true },
  duration: { title: "Duration (ms)", type: FILTER_TYPE.NUMERIC, aggregated: true }
}
