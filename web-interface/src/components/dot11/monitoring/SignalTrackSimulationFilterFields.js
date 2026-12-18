import {FILTER_TYPE} from "../../shared/filtering/Filters";
import {dot11FrequencyToChannel} from "../../../util/Tools";

export const SIGNAL_TRACK_SIMULATION_FILTER_FIELDS = {
  bssid: { title: "BSSID", type: FILTER_TYPE.STRING, value: (s) => s.bssid },
  channel: { title: "Channel", type: FILTER_TYPE.NUMERIC, value: (s) => dot11FrequencyToChannel(s.frequency) },
  tap: { title: "Tap", type: FILTER_TYPE.STRING, value: (s) => s.tap_name },
  frames: { title: "Frames", type: FILTER_TYPE.NUMERIC, value: (s) => s.frames },
  current_simultaneous_tracks: {
    title: "Tracks at the Same Time (Current)", type: FILTER_TYPE.NUMERIC, value: (s) => s.current_simultaneous_tracks
  },
  simulated_simultaneous_tracks: {
    title: "Tracks at the Same Time (Simulated)", type: FILTER_TYPE.NUMERIC, value: (s) => s.simulated_simultaneous_tracks
  }
}

export const SIGNAL_TRACK_SIMULATION_SORT_COLUMNS = {
  bssid: (s) => s.bssid,
  frequency: (s) => s.frequency,
  tap: (s) => s.tap_name,
  frames: (s) => s.frames,
  current: (s) => (s.current_alert ? 1000000 : 0) + s.current_simultaneous_tracks * 1000 + s.current_tracks,
  simulated: (s) => (s.simulated_alert ? 1000000 : 0) + s.simulated_simultaneous_tracks * 1000 + s.simulated_tracks
}
