export const EXPORT_TYPE_JSON = "JSON";
export const EXPORT_TYPE_CSV = "CSV";
export const EXPORT_TYPE_TEXT = "Text";

const ADDRESS_TYPES = ["L4_ADDRESS_NO_PORT", "INTERNAL_ADDRESS"];

export const exportValue = (column) => {
  return ADDRESS_TYPES.includes(column.type) && column.value ? column.value.address : column.value;
}
