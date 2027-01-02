import {monitorTypeToName} from "../../../monitors/shared/MonitorType";

export const ALLOWED_BLUETOOTH_MONITOR_TYPE_VALUES = [
  "BLUETOOTH_DEVICE"
];

export const BLUETOOTH_MONITOR_TYPE_SELECT_OPTIONS = ALLOWED_BLUETOOTH_MONITOR_TYPE_VALUES.map((type) => {
  return {name: monitorTypeToName(type), value: type};
});
