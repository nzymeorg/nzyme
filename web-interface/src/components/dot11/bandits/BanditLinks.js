import ApiRoutes from "../../../util/ApiRoutes";
import {withParameters} from "../../../util/Tools";
import {filteredLink, macFilter} from "../../ethernet/assets/details/AssetProfileHelpers";
import {inTimeRange} from "../disco/signal/DiscoSignalLinks";

export const BANDITS_HELP_LINK = "https://go.nzyme.org/wifi-bandits";

export const BANDITS_HELP_LINKS = {
  DEFINITIONS: "https://go.nzyme.org/wifi-bandits-definitions",
  RULES: "https://go.nzyme.org/wifi-bandits-rules",
  CUSTOM: "https://go.nzyme.org/wifi-bandits-custom",
  DETECTIONS: "https://go.nzyme.org/wifi-bandits-detections",
  SENDERS: "https://go.nzyme.org/wifi-bandits-senders",
  EXCLUSIONS: "https://go.nzyme.org/wifi-bandits-exclusions",
  SETTINGS: "https://go.nzyme.org/wifi-bandits-settings",
  ALERTS: "https://go.nzyme.org/wifi-bandits-alerts"
};

export function banditDefinitionLink(source, id) {
  return source === "CUSTOM"
      ? ApiRoutes.DOT11.BANDITS.CUSTOM_DETAILS(id)
      : ApiRoutes.DOT11.BANDITS.CONNECT_DETAILS(id);
}

export function banditDetectionsLink(source, id, timeRange) {
  const filters = {
    bandit_source: [{field: "bandit_source", operator: "bandit_source_equals", value: source}],
    bandit_id: [{field: "bandit_id", operator: "equals", value: id}]
  };

  return inTimeRange(filteredLink(ApiRoutes.DOT11.BANDITS.INDEX, filters), timeRange);
}

export function banditDetectionsOfBssidLink(bssid, timeRange) {
  return inTimeRange(filteredLink(ApiRoutes.DOT11.BANDITS.INDEX, macFilter("bssid", bssid)), timeRange);
}

export function banditDetectionsOfSsidLink(ssid, timeRange) {
  const filters = {ssid: [{field: "ssid", operator: "equals", value: ssid}]};

  return inTimeRange(filteredLink(ApiRoutes.DOT11.BANDITS.INDEX, filters), timeRange);
}

export function banditDetectionsOfFingerprintLink(fingerprint, timeRange) {
  const filters = {fingerprint: [{field: "fingerprint", operator: "equals", value: fingerprint}]};

  return inTimeRange(filteredLink(ApiRoutes.DOT11.BANDITS.INDEX, filters), timeRange);
}

export function banditDetectionsOfDeviceLink(deviceId, timeRange) {
  const filters = {device_id: [{field: "device_id", operator: "equals", value: deviceId}]};

  return inTimeRange(filteredLink(ApiRoutes.DOT11.BANDITS.INDEX, filters), timeRange);
}

export function createBanditExclusionLink(parameters) {
  return withParameters(ApiRoutes.DOT11.BANDITS.EXCLUSIONS.CREATE, parameters);
}
