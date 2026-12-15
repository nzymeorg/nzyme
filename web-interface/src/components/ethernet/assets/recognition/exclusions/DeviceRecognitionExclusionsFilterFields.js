import {FILTER_TYPE} from "../../../../shared/filtering/Filters";

export const DEVICE_RECOGNITION_EXCLUSIONS_FILTER_FIELDS = {
  name: { title: "Name", type: FILTER_TYPE.STRING },
  description: { title: "Description", type: FILTER_TYPE.STRING },
  enabled: { title: "Enabled", type: FILTER_TYPE.BOOLEAN },
  effect: { title: "Effect", type: FILTER_TYPE.STRING },
  mac: { title: "MAC Address", type: FILTER_TYPE.STRING },
  address_cidr: { title: "Network", type: FILTER_TYPE.STRING },
  match_count: { title: "Times Applied", type: FILTER_TYPE.NUMERIC }
}
