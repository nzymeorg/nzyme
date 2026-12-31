import ApiRoutes from "../../../../util/ApiRoutes";
import {withParameters} from "../../../../util/Tools";
import {filteredLink} from "../../../ethernet/assets/details/AssetProfileHelpers";
import {inTimeRange} from "../../disco/signal/DiscoSignalLinks";

export const DEVICE_DEFINITIONS_HELP_LINKS = {
  DEFINITIONS: "https://go.nzyme.org/wifi-device-definitions",
  RECOGNITION: "https://go.nzyme.org/wifi-device-definitions-recognition",
  EXCLUSIONS: "https://go.nzyme.org/wifi-device-definitions-exclusions"
};

export function bssidsRecognizedAsLink(deviceName, timeRange) {
  const filters = {device: [{field: "device", operator: "equals", value: deviceName}]};

  return inTimeRange(filteredLink(ApiRoutes.DOT11.NETWORKS.BSSIDS.INDEX, filters), timeRange);
}

export function createDeviceExclusionLink(parameters) {
  return withParameters(ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.EXCLUSIONS.CREATE, parameters);
}
