const UNSET = ["Not set", "No"];
const CAPABILITY_BIT = /^Bit (\d+): (.+)$/;

export function isUnset(value) {
  return value === null || value === undefined || UNSET.includes(value);
}

// The node names the bits of the extended capabilities "Bit 19: BSS Transition".
export function capabilityBit(fieldName) {
  const match = CAPABILITY_BIT.exec(fieldName);
  if (!match) {
    return null;
  }

  return {bit: "Bit " + match[1], name: match[2]};
}

export function fieldTitle(fieldName) {
  const capability = capabilityBit(fieldName);

  return capability ? capability.name + " (" + capability.bit + ")" : fieldName;
}
