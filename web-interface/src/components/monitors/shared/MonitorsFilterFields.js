import {FILTER_TYPE} from "../../shared/filtering/Filters";

export const monitorsFilterFields = (typeFilterType) => {
  return {
    name: { title: "Name", type: FILTER_TYPE.STRING },
    description: { title: "Description", type: FILTER_TYPE.STRING },
    type: { title: "Type", type: typeFilterType },
    enabled: { title: "Enabled", type: FILTER_TYPE.BOOLEAN },
    alerting_enabled: { title: "Alerting Enabled", type: FILTER_TYPE.BOOLEAN },
    alerted: { title: "Alerted", type: FILTER_TYPE.BOOLEAN },
    interval: { title: "Interval (Minutes)", type: FILTER_TYPE.NUMERIC },
    lookback: { title: "Lookback (Minutes)", type: FILTER_TYPE.NUMERIC },
    trigger_condition: { title: "Trigger Condition", type: FILTER_TYPE.NUMERIC },
    tap_count: { title: "Tap Count", type: FILTER_TYPE.NUMERIC }
  }
}

export const connectMonitorsFilterFields = (typeFilterType) => {
  return {
    name: { title: "Name", type: FILTER_TYPE.STRING },
    category: { title: "Category", type: FILTER_TYPE.STRING },
    description: { title: "Description", type: FILTER_TYPE.STRING },
    type: { title: "Type", type: typeFilterType },
    enabled: { title: "Enabled", type: FILTER_TYPE.BOOLEAN },
    alerting_enabled: { title: "Alerting Enabled", type: FILTER_TYPE.BOOLEAN },
    needs_newer_version: { title: "Needs Newer Version", type: FILTER_TYPE.BOOLEAN },
    interval: { title: "Interval (Minutes)", type: FILTER_TYPE.NUMERIC },
    lookback: { title: "Lookback (Minutes)", type: FILTER_TYPE.NUMERIC },
    trigger_condition: { title: "Trigger Condition", type: FILTER_TYPE.NUMERIC }
  }
}
