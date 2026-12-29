import {FILTER_TYPE} from "../shared/filtering/Filters";
import {tagOfLabel} from "./BluetoothTools";

export const BLUETOOTH_DEVICES_FILTER_FIELDS = {
  mac: { title: "MAC Address", type: FILTER_TYPE.MAC_ADDRESS },
  ouis: { title: "OUI", type: FILTER_TYPE.STRING },
  manufacturer_names: { title: "Manufacturer", type: FILTER_TYPE.STRING },
  tags: { title: "Type", type: FILTER_TYPE.STRING_ARRAY, value_transform: tagOfLabel },
  transports: { title: "Transport", type: FILTER_TYPE.STRING },
  names: { title: "Name", type: FILTER_TYPE.STRING },
}