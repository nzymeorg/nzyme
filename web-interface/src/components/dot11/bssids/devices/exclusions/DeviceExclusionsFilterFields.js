import {FILTER_TYPE} from "../../../../shared/filtering/Filters";

export const DEVICE_EXCLUSIONS_FILTER_FIELDS = {
  name: { title: "Name", type: FILTER_TYPE.STRING },
  description: { title: "Description", type: FILTER_TYPE.STRING },
  enabled: { title: "Enabled", type: FILTER_TYPE.BOOLEAN },
  device: { title: "Device Definition", type: FILTER_TYPE.STRING },
  bssid: { title: "BSSID", type: FILTER_TYPE.MAC_ADDRESS }
}

export const DEVICE_EXCLUSIONS_FILTERS_URL_PARAMETER = "device_exclusion_filters";
