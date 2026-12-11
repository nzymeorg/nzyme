import React, {useMemo, useState} from "react";
import VizTimeScrubber from "../viz/VizTimeScrubber";

const CLASSES = [
  ["located", "Enough Taps", colors => colors.root],
  ["recorded", "Too Few Taps", colors => colors.muted]
];

const strongest = bucket => bucket.readings.reduce((best, reading) => Math.max(best, reading[1]), -Infinity);

const signalHeight = strength => Math.max(2, Math.min(90, strength + 100));

export default function TrilaterationTimeline({timeline, timeWindow, setTimeWindow, onApply}) {

  const [metric, setMetric] = useState("signal");

  const buckets = useMemo(() => timeline.buckets.map(bucket => {
    const height = bucket.readings.length === 0 ? 0 : metric === "signal" ? signalHeight(strongest(bucket)) : bucket.readings.length;
    return {values: bucket.located ? [height, 0] : [0, height]};
  }), [timeline, metric]);

  const tooltip = index => {
    const bucket = timeline.buckets[index];
    if (bucket.readings.length === 0) {
      return <div>Not recorded</div>;
    }

    return (
      <>
        <div>
          {bucket.readings.length} {bucket.readings.length === 1 ? "tap" : "taps"}, strongest {Math.round(strongest(bucket))} dBm
        </div>
        <div>{bucket.located ? CLASSES[0][1] : CLASSES[1][1]}</div>
      </>
    );
  };

  const controls = (
    <div className="d-flex align-items-center me-2">
      <label htmlFor="trilateration-window-metric" className="me-2 small text-muted mb-0">Bars</label>
      <select id="trilateration-window-metric" className="form-select form-select-sm w-auto" value={metric}
              onChange={(e) => setMetric(e.target.value)}>
        <option value="signal">Signal Strength</option>
        <option value="taps">Taps</option>
      </select>
    </div>
  );

  return (
    <VizTimeScrubber id="trilateration-window" start={timeline.start} size={timeline.size} buckets={buckets}
                     classes={CLASSES} timeWindow={timeWindow} setTimeWindow={setTimeWindow} onApply={onApply}
                     tooltip={tooltip} controls={controls}
                     footer={max => max <= 0 ? null : metric === "signal"
                       ? "Tallest bar: " + Math.round(max - 100) + " dBm"
                       : "Tallest bar: " + max + (max === 1 ? " tap" : " taps")} />
  );

}
