import {FILTER_TYPE} from "../../../../shared/filtering/Filters";

export const ADVERTISEMENT_EXCLUSIONS_FILTER_FIELDS = {
  name: { title: "Name", type: FILTER_TYPE.STRING },
  description: { title: "Description", type: FILTER_TYPE.STRING },
  enabled: { title: "Enabled", type: FILTER_TYPE.BOOLEAN },
  bssid: { title: "BSSID", type: FILTER_TYPE.MAC_ADDRESS },
  fingerprint: { title: "Fingerprint", type: FILTER_TYPE.ACCESS_POINT_FINGERPRINT }
}
