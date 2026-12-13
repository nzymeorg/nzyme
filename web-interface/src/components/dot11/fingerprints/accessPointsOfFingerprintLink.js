import ApiRoutes from "../../../util/ApiRoutes";
import {Presets} from "../../shared/timerange/TimeRange";
import {serializeTimeRange} from "../../shared/timerange/TimeRangeUrl";
import {filteredLink} from "../../ethernet/assets/details/AssetProfileHelpers";

export default function accessPointsOfFingerprintLink(resolution, fingerprint, timeRange = Presets.RELATIVE_HOURS_24) {
  const field = "fingerprint_" + resolution.toLowerCase();
  const filters = {[field]: [{field: field, operator: "contains", value: fingerprint}]};

  return filteredLink(ApiRoutes.DOT11.NETWORKS.BSSIDS.INDEX, filters)
      + "&tr_timerange=" + encodeURIComponent(JSON.stringify(serializeTimeRange(timeRange)));
}
