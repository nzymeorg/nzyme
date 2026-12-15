import ApiRoutes from "../../../../util/ApiRoutes";
import {Presets} from "../../../shared/timerange/TimeRange";
import {serializeTimeRange} from "../../../shared/timerange/TimeRangeUrl";
import {filteredLink} from "../details/AssetProfileHelpers";

// The asset list opens on the last 24 hours, but a recognition also holds for assets that were last seen earlier.
export function recognizedAssetsLink(field, value) {
  return filteredLink(ApiRoutes.ETHERNET.ASSETS.INDEX,
      {[field]: [{field: field, operator: "equals", value: value}]})
      + "&tr_timerange=" + encodeURIComponent(JSON.stringify(serializeTimeRange(Presets.ALL_TIME)));
}

const MATCH_TITLES = {
  EQUALS: "Equals",
  DOMAIN: "Domain or subdomain",
  PREFIX: "Starts with",
  SUFFIX: "Ends with",
  CONTAINS: "Contains",
  GLOB: "Matches pattern"
}

export function matchTitle(match) {
  return MATCH_TITLES[match] ? MATCH_TITLES[match] : match;
}

export function segmentName(segment) {
  return segment.name ? segment.name : "Deleted segment";
}

export function alertingTitle(alerting) {
  if (!alerting || !alerting.enabled) {
    return "Off";
  }

  if (alerting.scope === "SEGMENTS") {
    return "In segments: " + alerting.segments.map(segmentName).join(", ");
  }

  return "Everywhere";
}
