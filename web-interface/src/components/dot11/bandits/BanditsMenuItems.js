import ApiRoutes from "../../../util/ApiRoutes";

export const BANDITS_MENU_ITEMS = [
  {name: "Detected Bandits", href: ApiRoutes.DOT11.BANDITS.INDEX},
  {name: "Definitions", href: ApiRoutes.DOT11.BANDITS.DEFINITIONS, with_permission: "dot11_monitoring_manage"},
  {name: "Exclusions", href: ApiRoutes.DOT11.BANDITS.EXCLUSIONS.INDEX},
  {name: "Settings", href: ApiRoutes.DOT11.BANDITS.SETTINGS, with_permission: "dot11_monitoring_manage"},
]
