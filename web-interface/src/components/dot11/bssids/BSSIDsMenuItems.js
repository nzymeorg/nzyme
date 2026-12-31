import ApiRoutes from "../../../util/ApiRoutes";

export const BSSIDS_MENU_ITEMS = [
  {name: "BSSIDs", href: ApiRoutes.DOT11.NETWORKS.BSSIDS.INDEX},
  {name: "Anomalies", href: ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.INDEX},
  {name: "Device Definitions", href: ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.INDEX},
  {name: "Settings", href: ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS, with_permission: "dot11_monitoring_manage"},
]
