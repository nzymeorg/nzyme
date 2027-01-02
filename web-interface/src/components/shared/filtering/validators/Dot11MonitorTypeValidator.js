import {monitorTypeToName} from "../../../monitors/shared/MonitorType";

export const ALLOWED_DOT11_MONITOR_TYPE_VALUES = [
  "DOT11_BSSID",
  "DOT11_CLIENT_CONNECTED",
  "DOT11_CLIENT_DISCONNECTED",
  "DOT11_DISCO_FRAME",
  "DOT11_CHANNEL_SWITCH"
];

export const DOT11_MONITOR_TYPE_SELECT_OPTIONS = ALLOWED_DOT11_MONITOR_TYPE_VALUES.map((type) => {
  return {name: monitorTypeToName(type), value: type};
});
