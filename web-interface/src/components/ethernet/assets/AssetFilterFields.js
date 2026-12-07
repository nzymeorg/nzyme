import {FILTER_TYPE} from "../../shared/filtering/Filters";

export const ASSET_FILTER_FIELDS = {
  mac: { title: "MAC Address", type: FILTER_TYPE.MAC_ADDRESS },
  tag: { title: "Tag", type: FILTER_TYPE.ASSET_TAG },
  hostname: { title: "Hostname", type: FILTER_TYPE.STRING, aggregated: true },
  ip_address: { title: "IP Address", type: FILTER_TYPE.IP_ADDRESS, aggregated: true },
  is_active: { title: "Is Active", type: FILTER_TYPE.BOOLEAN }
}