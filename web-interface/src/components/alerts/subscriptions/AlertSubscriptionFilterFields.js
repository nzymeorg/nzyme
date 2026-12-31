import {FILTER_TYPE} from "../../shared/filtering/Filters";

export const ALERT_SUBSCRIPTION_FILTER_FIELDS = {
  name: { title: "Detection Name", type: FILTER_TYPE.STRING },
  subsystem: { title: "Subsystem", type: FILTER_TYPE.STRING },
  subscriptions: { title: "Subscriptions", type: FILTER_TYPE.NUMERIC }
}
