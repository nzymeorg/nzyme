import numeral from "numeral";

const count = (value, singular, plural) => {
  return numeral(value).format("0,0") + " " + (value === 1 ? singular : plural);
}

const atLimit = (value, limit) => {
  return limit && value >= limit ? "more than " : "";
}

export function countAtLimit(value, limit) {
  return numeral(value).format("0,0") + (limit && value >= limit ? " or more" : "");
}

const peak = (a) => {
  return (a.peak_limit && a.peak >= a.peak_limit ? "" : "up to ") + countAtLimit(a.peak, a.peak_limit);
}

const SSIDS_PER_REPORT = 32;

export const ADVERTISEMENT_ANOMALY_TYPES = {

  MULTIPLE_SSIDS: {
    name: "Multiple SSIDs",
    helpLink: "https://go.nzyme.org/wifi-advertisement-anomalies-multiple-ssids",
    observed: (a) => `The tap recorded ${atLimit(a.ssid_count, a.ssid_limit)}`
        + `${count(a.ssid_count, "SSID", "different SSIDs")} in beacons and probe `
        + `responses sent from this address, ${peak(a)} of them within 15 minutes.`
        + (a.requested_ssid_count > 0
            ? ` Clients had asked for ${numeral(a.requested_ssid_count).format("0,0")} of these SSIDs before this `
              + `address first advertised them.`
            : "")
        + (a.dropped_ssid_frames > 0
            ? ` The tap keeps ${SSIDS_PER_REPORT} SSIDs per BSSID and report and left further SSIDs out.`
            : ""),
    meaning: "A BSSID normally advertises one SSID. A BSSID that advertises many SSIDs is most likely a KARMA or "
        + "MANA attack tool that answers with the SSIDs clients ask for, a tool that sends lists of common SSIDs, "
        + "or someone who sends frames in the name of this BSSID.",
    falsePositives: [
      "The SSID of the BSSID was changed several times.",
      "The device is test equipment.",
      "The device is one of the few that advertise several SSIDs from one BSSID by design."
    ]
  },

  BEACON_SWARM: {
    name: "Beacon Swarm",
    helpLink: "https://go.nzyme.org/wifi-advertisement-anomalies-beacon-swarm",
    observed: (a) => (countsBssids(a)
            ? `The tap recorded ${atLimit(a.bssid_count, a.bssid_limit)}`
              + `${count(a.bssid_count, "BSSID", "BSSIDs")} that it had not seen before, `
              + `${peak(a)} of them within 15 minutes. They advertise `
              + `${count(a.ssid_count, "SSID", "different SSIDs")}. `
            : `The tap recorded ${atLimit(a.ssid_count, a.ssid_limit)}`
              + `${count(a.ssid_count, "network", "networks")} on ${atLimit(a.bssid_count, a.bssid_limit)}`
              + `${count(a.bssid_count, "BSSID", "BSSIDs")} that it had not seen before, `
              + `${peak(a)} networks within 15 minutes. `)
        + (a.fingerprint_count === 1
            ? "All of them have the same fingerprint."
            : `They have ${count(a.fingerprint_count, "fingerprint", "different fingerprints")}.`)
        + (a.requested_ssid_count > 0
            ? ` Clients had asked for ${numeral(a.requested_ssid_count).format("0,0")} of these SSIDs before the `
              + `networks appeared.`
            : ""),
    meaning: "Many networks that appear at once, each with a BSSID of its own, are most likely sent by one "
        + "transmitter, above all when they have the same fingerprint. The sender learns which of the networks the "
        + "devices in range know from the devices that try to connect.",
    falsePositives: [
      "The tap was moved to another place, listens on new channels or got another WiFi adapter.",
      "A new SSID was set up or WiFi equipment was replaced, and many BSSIDs appeared at once.",
      "Many devices of the same make were switched on or arrived together, like the hotspots of a fleet of "
          + "vehicles.",
      "The networks come from test equipment."
    ]
  }

}

export function countsBssids(anomaly) {
  return anomaly.detection_rule === "BSSIDS_OF_ONE_FINGERPRINT";
}

export function swarmThreshold(anomaly) {
  const threshold = numeral(anomaly.threshold).format("0,0");

  switch (anomaly.detection_rule) {
    case "BSSIDS_OF_ONE_FINGERPRINT":
      return threshold + " new BSSIDs with the same fingerprint within 15 minutes";
    case "NETWORKS_OF_ONE_FINGERPRINT":
      return threshold + " new networks with the same fingerprint within 15 minutes";
    default:
      return threshold + " new networks within 15 minutes";
  }
}

export function isBeaconSwarm(anomaly) {
  return anomaly.anomaly_type === "BEACON_SWARM";
}

export function advertisementAnomalyTypeToName(type, title = null) {
  return ADVERTISEMENT_ANOMALY_TYPES[type] ? ADVERTISEMENT_ANOMALY_TYPES[type].name : (title ? title : type);
}
