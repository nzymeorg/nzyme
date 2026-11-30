export const ALLOWED_VPN_TYPE_VALUES = ["WireGuard", "OpenVPN", "DERP"];

export const VPN_TYPE_SELECT_OPTIONS = ALLOWED_VPN_TYPE_VALUES.map((type) => {
  return {name: type, value: type};
});
