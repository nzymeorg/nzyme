import {FILTER_TYPE} from "../../../shared/filtering/Filters";

export const VNC_FILTER_FIELDS = {
  session_key: { title: "Session ID", type: FILTER_TYPE.STRING },
  client_address: { title: "Client IP Address", type: FILTER_TYPE.IP_ADDRESS },
  client_mac: { title: "Client MAC Address", type: FILTER_TYPE.MAC_ADDRESS },
  client_tag: { title: "Client Asset Tag", type: FILTER_TYPE.ASSET_TAG },
  client_version: { title: "Client Protocol Version", type: FILTER_TYPE.STRING },
  server_address: { title: "Server IP Address", type: FILTER_TYPE.IP_ADDRESS },
  server_port: { title: "Server Port", type: FILTER_TYPE.PORT_NUMBER },
  server_mac: { title: "Server MAC Address", type: FILTER_TYPE.MAC_ADDRESS },
  server_tag: { title: "Server Asset Tag", type: FILTER_TYPE.ASSET_TAG },
  server_version: { title: "Server Protocol Version", type: FILTER_TYPE.STRING },
  security_types_offered: { title: "Offered Security Types", type: FILTER_TYPE.STRING_ARRAY },
  security_type: { title: "Security Type", type: FILTER_TYPE.STRING },
  authentication: { title: "Authentication", type: FILTER_TYPE.VNC_AUTHENTICATION },
  failure_reason: { title: "Failure Reason", type: FILTER_TYPE.STRING },
  desktop_name: { title: "Desktop Name", type: FILTER_TYPE.STRING },
  reverse_connection: { title: "Reverse Connection", type: FILTER_TYPE.BOOLEAN },
  connection_status: { title: "Status", type: FILTER_TYPE.CONNECTION_STATUS },
  bytes_count: { title: "Bytes", type: FILTER_TYPE.NUMERIC },
  duration: { title: "Duration (ms)", type: FILTER_TYPE.NUMERIC }
}
