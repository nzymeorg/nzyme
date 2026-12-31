import {FILTER_TYPE} from "../../shared/filtering/Filters";

export const BANDIT_DEFINITION_FILTER_FIELDS = {
  name: { title: "Name", type: FILTER_TYPE.STRING },
  category: { title: "Category", type: FILTER_TYPE.STRING },
  source: { title: "Source", type: FILTER_TYPE.BANDIT_SOURCE },
  description: { title: "Description", type: FILTER_TYPE.STRING },
  rules: { title: "Rules", type: FILTER_TYPE.NUMERIC },
  enabled: { title: "Enabled", type: FILTER_TYPE.BOOLEAN }
}
