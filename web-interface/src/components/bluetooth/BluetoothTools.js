import React from "react";

export const transformTransport = (transport, fullName) => {
  if (transport === "bredr") {
    return <span title="Bluetooth Classic">{fullName ? "Bluetooth Classic" : "Classic"}</span>;
  }

  if (transport === "le") {
    return <span title="Bluetooth Low Energy">{fullName ? "Bluetooth Low Energy" : "LE"}</span>;
  }

  return transport;
}

const TAG_LABELS = {
  apple_find_my_paired: "Apple \"Find My\" (Paired)",
  apple_find_my_near_owner: "Apple \"Find My\" (Near Owner)",
  apple_find_my_separated: "Apple \"Find My\" (Separated)",
  apple_find_my_unpaired: "Apple \"Find My\" (Unpaired)",
  apple_airpods: "Apple AirPods",
  apple_airpods_pairing_mode: "Apple AirPods (Pairing Mode)",
  apple_beats: "Beats",
  apple_beats_pairing_mode: "Beats (Pairing Mode)",
  apple_headphones: "Apple Headphones (Unknown Model)",
  apple_headphones_pairing_mode: "Apple Headphones (Unknown Model, Pairing Mode)",
  meshtastic_node: "Meshtastic Node",
  location_tracker_near_owner: "Location Tracker (Near Owner)",
  location_tracker_separated: "Location Tracker (Separated)",
  google_find_hub: "Google \"Find Hub\"",
  google_find_hub_separated: "Google \"Find Hub\" (Separated)"
}

export const transformTag = (tag) => {
  return Object.hasOwn(TAG_LABELS, tag) ? TAG_LABELS[tag] : tag;
}

export const tagOfLabel = (label) => {
  const normalize = (text) => String(text).replaceAll("\"", "").trim().toLowerCase();
  const tag = Object.keys(TAG_LABELS).find((t) => normalize(TAG_LABELS[t]) === normalize(label));

  return tag ? tag : label;
}
