import ApiRoutes from "../../../../util/ApiRoutes";
import {filteredLink, macFilter} from "../../../ethernet/assets/details/AssetProfileHelpers";
import {inTimeRange} from "../../disco/signal/DiscoSignalLinks";

export function advertisementAnomaliesLink(bssid, anomalyType, timeRange) {
  const filters = bssid ? macFilter("bssid", bssid) : {};
  if (anomalyType) {
    filters.anomaly_type = [{field: "anomaly_type", operator: "advertisement_anomaly_type_equals", value: anomalyType}];
  }

  return inTimeRange(filteredLink(ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.INDEX, filters), timeRange);
}

export function beaconSwarmsWithFingerprintLink(fingerprint, timeRange) {
  const filters = {fingerprint: [{field: "fingerprint", operator: "equals", value: fingerprint}]};

  return inTimeRange(filteredLink(ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.INDEX, filters), timeRange);
}

export function createExclusionLink(field, value) {
  return ApiRoutes.DOT11.NETWORKS.BSSIDS.EXCLUSIONS.CREATE + "?" + field + "=" + encodeURIComponent(value);
}

export function clientsAskingForSsidLink(ssid, timeRange) {
  const filters = {probe_request: [{field: "probe_request", operator: "equals", value: ssid}]};

  return inTimeRange(filteredLink(ApiRoutes.DOT11.CLIENTS.DISCONNECTED, filters), timeRange);
}

export function bssidsAdvertisingSsidLink(ssid, timeRange) {
  const filters = {advertised_ssid: [{field: "advertised_ssid", operator: "equals", value: ssid}]};

  return inTimeRange(filteredLink(ApiRoutes.DOT11.NETWORKS.BSSIDS.INDEX, filters), timeRange);
}
