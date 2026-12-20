export const NO_COUNTRY_CODE = "NONE";
export const INVALID_COUNTRY_CODE = "INVALID";

export const MAX_COUNTRY_CODES_OF_NETWORK = 32;

export function isCountryCode(value) {
  return /^[A-Za-z0-9]{2}$/.test(value);
}

export function countryCodeToName(value) {
  switch (value) {
    case NO_COUNTRY_CODE:
      return "No country code";
    case INVALID_COUNTRY_CODE:
      return "Invalid country code";
    default:
      return value;
  }
}
