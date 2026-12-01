import numeral from "numeral";
import {dot11FrequencyToChannel} from "../../../../util/Tools";
import {channelSwitchAnomalyToName} from "../ChannelSwitchNames";

const count = (value, singular, plural) => {
  return numeral(value).format("0,0") + " " + (value === 1 ? singular : plural);
}

const frames = (cs) => {
  switch (cs.frame_type) {
    case "BEACON":
      return count(cs.frame_count, "beacon", "beacons");
    case "PROBE_RESPONSE":
      return count(cs.frame_count, "probe response", "probe responses");
    case "ACTION":
      return count(cs.frame_count, "action frame", "action frames");
    default:
      return count(cs.frame_count, "frame", "frames");
  }
}

const previousChannel = (cs) => cs.frequency ? "channel " + dot11FrequencyToChannel(cs.frequency) : "its channel";

const SUPPORTING = "This anomaly supports the others and does not raise an alert on its own.";

export const CHANNEL_SWITCH_NOT_FOLLOWED_OUTCOMES = ["STAYED", "BOTH_CHANNELS"];

export const CHANNEL_SWITCH_ANOMALY_TYPES = {

  INVALID_CHANNEL: {
    helpLink: "https://go.nzyme.org/channel-switches-anomalies",
    observed: (cs) => `The tap recorded ${frames(cs)} that announced a switch to channel ${cs.new_channel}. The `
        + `access point cannot operate on that channel.`,
    meaning: "An access point announces a channel it can move to. A channel that does not exist in its band, or "
        + "channel 14 for an access point that is not an 802.11b access point in Japan, takes the clients that follow "
        + "the announcement to a channel where nothing answers them.",
    falsePositives: [
      "An access point that moves to another band and names it with a country specific operating class.",
      "A damaged frame that passed its check."
    ]
  },

  REPEATED_TIMESTAMP: {
    helpLink: "https://go.nzyme.org/channel-switches-anomalies",
    observed: (cs) => `${count(cs.timestamp_repetitions, "beacon", "beacons")} with the announcement in a row `
        + `carried the same timestamp.`,
    meaning: "An access point stamps every beacon with the time it is sent. A tool that captures one beacon, adds "
        + "the announcement and sends it over and over sends the same timestamp every time.",
    falsePositives: []
  },

  TIMESTAMP_MISMATCH: {
    helpLink: "https://go.nzyme.org/channel-switches-anomalies",
    observed: (cs) => `${count(cs.timestamp_mismatch_frames, "beacon", "beacons")} with the announcement carried a `
        + `timestamp that is more than five seconds off the clock of the beacons without it.`,
    meaning: "The timestamps of the beacons of an access point continue one clock. Beacons with the announcement "
        + "that do not continue it were sent by another transmitter with the address of the access point.",
    falsePositives: [
      "The access point restarted, which resets its clock, right before it announced the switch."
    ]
  },

  INTERLEAVED_BEACONS: {
    helpLink: "https://go.nzyme.org/channel-switches-anomalies",
    observed: (cs) => `${count(cs.interleaved_beacons, "beacon", "beacons")} without the announcement arrived `
        + `between frames with it.`,
    meaning: "An access point that announces a switch does so in every beacon until it switches. Beacons without "
        + "the announcement in between are the access point going on as usual while someone else announces the "
        + "switch in its name.",
    falsePositives: [
      "An access point that announces a switch in action frames or probe responses but not in every beacon.",
      "An access point that withdrew an announcement and made it again within seconds."
    ]
  },

  SIGNAL_MISMATCH: {
    helpLink: "https://go.nzyme.org/channel-switches-signal-mismatch",
    observed: () => "At least half of the frames with the announcement that the tap recorded on a channel arrived "
        + "far outside the signal strength range of the beacons of the access point.",
    meaning: "Everything an access point sends comes from the same place, so its frames arrive at a tap in the "
        + "range of the beacons it sent just before. Frames with the announcement that are far outside that range "
        + "were sent from somewhere else with the address of the access point.",
    falsePositives: [
      "Something between the access point and the tap moved, or the access point changed its transmit power.",
      "A second access point uses the same BSSID."
    ]
  },

  STATIC_COUNT: {
    helpLink: "https://go.nzyme.org/channel-switches-anomalies",
    observed: (cs) => `${count(cs.frame_count, "beacon", "beacons")} carried the same countdown of ${cs.count_min}.`,
    meaning: "An access point counts down the beacons until the switch. A tool that sends one prepared beacon "
        + "repeats the same count. " + SUPPORTING,
    falsePositives: [
      "An unusual access point that repeats the same countdown in many beacons."
    ]
  },

  TRAILING_ELEMENT: {
    helpLink: "https://go.nzyme.org/channel-switches-anomalies",
    observed: (cs) => `${count(cs.trailing_element_frames, "beacon", "beacons")} carried the announcement as the `
        + `last element.`,
    meaning: "An access point puts the announcement among the other elements of its beacon. A tool appends it to "
        + "the end of a beacon it captured. " + SUPPORTING,
    falsePositives: [
      "An unusual access point that puts the announcement at the end of its beacons."
    ]
  },

  STAYED: {
    name: "Announcement Not Followed",
    helpLink: "https://go.nzyme.org/channel-switches-outcome",
    observed: (cs) => `The access point announced a switch from ${previousChannel(cs)} to channel ${cs.new_channel} `
        + `and was still on ${previousChannel(cs)} in the five minutes after it, or was never recorded on the new `
        + `channel.`,
    meaning: "An access point moves to the announced channel when the countdown ends. Clients that follow an "
        + "announcement the access point does not follow lose their connection. This is what a forged announcement "
        + "leaves behind.",
    falsePositives: [
      "The access point switched and returned to its channel within the five minutes.",
      "The access point withdrew the announcement."
    ]
  },

  BOTH_CHANNELS: {
    name: "BSSID on Both Channels",
    helpLink: "https://go.nzyme.org/channel-switches-outcome",
    observed: (cs) => `After the announcement, the BSSID was on ${previousChannel(cs)} and on channel `
        + `${cs.new_channel} at the same time.`,
    meaning: "An access point is on one channel at a time. A BSSID on two channels at once has a second "
        + "transmitter, for example a copy of the access point that waits for its clients on the announced channel.",
    falsePositives: [
      "Two radios of one access point, or of a mesh, that use the same BSSID on both channels."
    ]
  }

}

export function channelSwitchAnomalyTypesOf(cs) {
  return cs.anomalies.concat(CHANNEL_SWITCH_NOT_FOLLOWED_OUTCOMES.includes(cs.outcome) ? [cs.outcome] : []);
}

export function channelSwitchAnomalyTypeToName(type) {
  const known = CHANNEL_SWITCH_ANOMALY_TYPES[type];
  return known && known.name ? known.name : channelSwitchAnomalyToName(type);
}

export function channelSwitchAnomalyTitle(cs) {
  const types = channelSwitchAnomalyTypesOf(cs);

  if (types.length === 0) {
    return "Channel Switch Announcement";
  }

  return types.length === 1 ? channelSwitchAnomalyTypeToName(types[0]) : "Channel Switch Anomalies";
}

export function channelSwitchAnomalySummary(cs) {
  return `${frames(cs)} that announced channel ${cs.new_channel}`;
}

export function channelSwitchAnomalyTypeFilterField(type) {
  return CHANNEL_SWITCH_NOT_FOLLOWED_OUTCOMES.includes(type) ? "outcome" : "anomaly";
}
