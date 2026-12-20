import {ADVERTISEMENT_ANOMALY_TYPES} from "../../../dot11/bssids/anomalies/AdvertisementAnomalyTypes";

export const ALLOWED_ADVERTISEMENT_ANOMALY_TYPE_VALUES = Object.keys(ADVERTISEMENT_ANOMALY_TYPES);

export const ADVERTISEMENT_ANOMALY_TYPE_SELECT_OPTIONS = ALLOWED_ADVERTISEMENT_ANOMALY_TYPE_VALUES.map((type) => {
  return {name: ADVERTISEMENT_ANOMALY_TYPES[type].name, value: type};
});
