import {FILTER_TYPE} from "../../../shared/filtering/Filters";

export const BANDIT_EXCLUSIONS_FILTER_FIELDS = {
  name: { title: "Name", type: FILTER_TYPE.STRING },
  description: { title: "Description", type: FILTER_TYPE.STRING },
  enabled: { title: "Enabled", type: FILTER_TYPE.BOOLEAN },
  bandit_name: { title: "Bandit", type: FILTER_TYPE.STRING },
  bssid: { title: "BSSID", type: FILTER_TYPE.MAC_ADDRESS },
  ssid: { title: "SSID", type: FILTER_TYPE.STRING },
  fingerprint: { title: "Fingerprint", type: FILTER_TYPE.ACCESS_POINT_FINGERPRINT },
  device_id: { title: "Device ID", type: FILTER_TYPE.STRING }
}
