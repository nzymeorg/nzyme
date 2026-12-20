import ApiRoutes from "../../../util/ApiRoutes";

export const BSSIDS_MENU_ITEMS = [
  {name: "BSSIDs", href: ApiRoutes.DOT11.NETWORKS.BSSIDS.INDEX},
  {name: "Anomalies", href: ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.INDEX},
  {name: "Settings", href: ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS, with_permission: "dot11_monitoring_manage"},
]
