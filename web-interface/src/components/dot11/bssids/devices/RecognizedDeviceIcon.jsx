import React from "react";

const NAMED = 5;

export default function RecognizedDeviceIcon({devices}) {

  if (!devices || devices.length === 0) {
    return null;
  }

  const names = [...devices.filter((d) => d.bandit), ...devices.filter((d) => !d.bandit)].map((d) => d.name);
  const more = names.length - NAMED;

  return <i className={"fa-solid fa-fingerprint recognized-device" + (devices.some((d) => d.bandit) ? " text-danger" : "")}
            title={"Recognized as " + names.slice(0, NAMED).join(", ") + (more > 0 ? " and " + more + " more" : "")} />

}
