import {FILTER_TYPE} from "../../../../shared/filtering/Filters";

export const EVENT_TYPE_FILTER_FIELDS = {
  name: { title: "Name", type: FILTER_TYPE.STRING },
  category: { title: "Category", type: FILTER_TYPE.STRING },
  subscriptions: { title: "Subscriptions", type: FILTER_TYPE.NUMERIC }
}

export const EVENT_TYPE_FILTERS_URL_PARAMETER = "event_type_filters";
