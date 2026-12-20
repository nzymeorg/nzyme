import {FILTER_TYPE} from "../../../shared/filtering/Filters";

export const ADVERTISEMENT_ANOMALY_FILTER_FIELDS = {
  anomaly_type: { title: "Anomaly", type: FILTER_TYPE.ADVERTISEMENT_ANOMALY_TYPE },
  bssid: { title: "BSSID", type: FILTER_TYPE.MAC_ADDRESS },
  ssid: { title: "Advertised SSID", type: FILTER_TYPE.STRING },
  ssid_count: { title: "Advertised SSIDs", type: FILTER_TYPE.NUMERIC },
  fingerprint: { title: "Fingerprint", type: FILTER_TYPE.ACCESS_POINT_FINGERPRINT }
}
