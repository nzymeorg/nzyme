import {FILTER_TYPE} from "../../shared/filtering/Filters";

export const BANDIT_DETECTION_FILTER_FIELDS = {
  bandit_name: { title: "Bandit", type: FILTER_TYPE.STRING },
  bandit_source: { title: "Bandit Source", type: FILTER_TYPE.BANDIT_SOURCE },
  bandit_id: { title: "Bandit ID", type: FILTER_TYPE.STRING },
  bssid: { title: "BSSID", type: FILTER_TYPE.MAC_ADDRESS },
  device_name: { title: "Device Name", type: FILTER_TYPE.STRING },
  device_id: { title: "Device ID", type: FILTER_TYPE.STRING },
  ssid: { title: "Advertised SSID", type: FILTER_TYPE.STRING },
  fingerprint: { title: "Fingerprint", type: FILTER_TYPE.ACCESS_POINT_FINGERPRINT }
}
