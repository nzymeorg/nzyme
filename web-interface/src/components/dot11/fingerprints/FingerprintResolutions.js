export const FINGERPRINT_RESOLUTIONS = [
  {id: "HIGH", title: "High"},
  {id: "MEDIUM", title: "Medium"},
  {id: "LOW", title: "Low"}
];

export function resolutionTitle(id) {
  const resolution = FINGERPRINT_RESOLUTIONS.find((r) => r.id === id);
  return resolution ? resolution.title : id;
}

export function sourceFrames(inBeacons, inProbeResponses) {
  const frames = [];
  if (inBeacons) {
    frames.push("Beacons");
  }
  if (inProbeResponses) {
    frames.push("Probe Responses");
  }

  return frames.length === 0 ? null : frames.join(", ");
}

export function parameterTitles(parameters) {
  return parameters.map((parameter) => parameter.title).join(", ");
}
