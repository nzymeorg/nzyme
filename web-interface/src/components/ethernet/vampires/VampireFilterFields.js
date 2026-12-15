import {FILTER_TYPE} from "../../shared/filtering/Filters";

// Fields of the finding itself. A finding can outlive its asset, so nothing here depends on the asset.
export const VAMPIRE_FILTER_FIELDS = {
  mac: { title: "MAC Address", type: FILTER_TYPE.MAC_ADDRESS },
  hostname: { title: "Hostname", type: FILTER_TYPE.STRING },
  vampire: { title: "Vampire", type: FILTER_TYPE.STRING },
  category: { title: "Category", type: FILTER_TYPE.STRING },
  vendor: { title: "Vendor", type: FILTER_TYPE.STRING },
  is_recognized: { title: "Is Recognized", type: FILTER_TYPE.BOOLEAN }
}
