export const ALLOWED_RDP_NEGOTIATION_VALUES = ["Succeeded", "Failed"];

export const RDP_NEGOTIATION_SELECT_OPTIONS = ALLOWED_RDP_NEGOTIATION_VALUES.map((value) => {
  return {name: value, value: value};
});
