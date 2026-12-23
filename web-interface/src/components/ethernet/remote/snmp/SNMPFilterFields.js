import {FILTER_TYPE} from "../../../shared/filtering/Filters";

export const SNMP_FILTER_FIELDS = {
  pair_key: { title: "ID", type: FILTER_TYPE.STRING },
  manager_address: { title: "Manager IP Address", type: FILTER_TYPE.IP_ADDRESS },
  manager_mac: { title: "Manager MAC Address", type: FILTER_TYPE.MAC_ADDRESS },
  manager_tag: { title: "Manager Asset Tag", type: FILTER_TYPE.ASSET_TAG },
  agent_address: { title: "Agent IP Address", type: FILTER_TYPE.IP_ADDRESS },
  agent_mac: { title: "Agent MAC Address", type: FILTER_TYPE.MAC_ADDRESS },
  agent_tag: { title: "Agent Asset Tag", type: FILTER_TYPE.ASSET_TAG },
  type: { title: "Type", type: FILTER_TYPE.STRING },
  version: { title: "Version", type: FILTER_TYPE.STRING },
  community: { title: "Community", type: FILTER_TYPE.STRING },
  community_type: { title: "Community Type", type: FILTER_TYPE.STRING },
  user_name: { title: "User Name", type: FILTER_TYPE.STRING },
  security_level: { title: "Security Level", type: FILTER_TYPE.STRING },
  engine_id: { title: "Engine ID", type: FILTER_TYPE.STRING, aggregated: true },
  system_name: { title: "System Name", type: FILTER_TYPE.STRING, aggregated: true },
  system_description: { title: "System Description", type: FILTER_TYPE.STRING, aggregated: true },
  read_requests: { title: "Read Requests", type: FILTER_TYPE.NUMERIC, aggregated: true },
  write_requests: { title: "Write Requests", type: FILTER_TYPE.NUMERIC, aggregated: true },
  responses: { title: "Responses", type: FILTER_TYPE.NUMERIC, aggregated: true },
  error_responses: { title: "Error Responses", type: FILTER_TYPE.NUMERIC, aggregated: true },
  notifications: { title: "Notifications", type: FILTER_TYPE.NUMERIC, aggregated: true },
  messages: { title: "Messages", type: FILTER_TYPE.NUMERIC, aggregated: true },
  bytes_count: { title: "Bytes", type: FILTER_TYPE.NUMERIC, aggregated: true }
}
