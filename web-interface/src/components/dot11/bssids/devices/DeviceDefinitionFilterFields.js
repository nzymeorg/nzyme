import {FILTER_TYPE} from "../../../shared/filtering/Filters";

export const WIFI_DEVICE_DEFINITION_FILTER_FIELDS = {
  name: { title: "Name", type: FILTER_TYPE.STRING },
  category: { title: "Category", type: FILTER_TYPE.STRING },
  bandit: { title: "Bandit", type: FILTER_TYPE.BOOLEAN },
  description: { title: "Description", type: FILTER_TYPE.STRING },
  rules: { title: "Rules", type: FILTER_TYPE.NUMERIC }
}
