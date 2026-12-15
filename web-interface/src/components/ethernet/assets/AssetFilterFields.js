import {FILTER_TYPE} from "../../shared/filtering/Filters";

export const ASSET_FILTER_FIELDS = {
  mac: { title: "MAC Address", type: FILTER_TYPE.MAC_ADDRESS },
  tag: { title: "Tag", type: FILTER_TYPE.ASSET_TAG },
  hostname: { title: "Hostname", type: FILTER_TYPE.STRING, aggregated: true },
  ip_address: { title: "IP Address", type: FILTER_TYPE.IP_ADDRESS, aggregated: true },
  device: { title: "Recognized Device", type: FILTER_TYPE.STRING },
  device_category: { title: "Device Category", type: FILTER_TYPE.STRING },
  device_vendor: { title: "Device Vendor", type: FILTER_TYPE.STRING },
  is_vampire: { title: "Is Vampire", type: FILTER_TYPE.BOOLEAN },
  has_conflicting_devices: { title: "Has Conflicting Devices", type: FILTER_TYPE.BOOLEAN },
  mdns_service: { title: "mDNS Service", type: FILTER_TYPE.STRING },
  mdns_instance: { title: "mDNS Instance", type: FILTER_TYPE.STRING },
  mdns_txt: { title: "mDNS TXT String", type: FILTER_TYPE.STRING },
  is_active: { title: "Is Active", type: FILTER_TYPE.BOOLEAN }
}