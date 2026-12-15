import {FILTER_TYPE} from "../../../shared/filtering/Filters";

export const DEVICE_DEFINITION_FILTER_FIELDS = {
  name: { title: "Name", type: FILTER_TYPE.STRING },
  category: { title: "Category", type: FILTER_TYPE.STRING },
  vendor: { title: "Vendor", type: FILTER_TYPE.STRING },
  is_vampire: { title: "Is Vampire", type: FILTER_TYPE.BOOLEAN },
  recognition_enabled: { title: "Recognition Enabled", type: FILTER_TYPE.BOOLEAN },
  recognized_assets: { title: "Recognized Assets", type: FILTER_TYPE.NUMERIC }
}
