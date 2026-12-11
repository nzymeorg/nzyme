import React, {useMemo, useState} from "react";
import moment from "moment";
import VizTimeScrubber from "../../shared/viz/VizTimeScrubber";
import {formatBytes, formatCount} from "../assets/details/AssetProfileHelpers";
import {formatDurationMs} from "../../../util/Tools";

const CLASSES = [
  ["internal", "Internal", (c) => c.internalLink],
  ["outbound", "Outbound", (c) => c.outbound],
  ["inbound", "Inbound", (c) => c.inbound],
  ["external", "External to external", (c) => c.muted]
];

export default function TopologyTimeline({timeline, timeWindow, setTimeWindow, onApply}) {

  const [metric, setMetric] = useState("bytes");

  const buckets = useMemo(() => timeline.buckets.map((b) => ({values: CLASSES.map(([key]) => b[metric + "_" + key])})),
      [timeline, metric]);

  const size = timeline.bucket_size_ms;
  const start = timeline.buckets.length > 0 ? moment(timeline.buckets[0].bucket).valueOf() : 0;

  const tooltip = (index) => {
    const bucket = timeline.buckets[index];
    return CLASSES.map(([key, title]) => (
        <div key={key}>
          {title}: {formatCount(bucket["sessions_" + key])} {bucket["sessions_" + key] === 1 ? "session" : "sessions"}, {formatBytes(bucket["bytes_" + key])}
        </div>
    ));
  };

  const controls = (
      <div className="d-flex align-items-center me-2">
        <label htmlFor="topology-window-metric" className="me-2 small text-muted mb-0">Bars</label>
        <select id="topology-window-metric" className="form-select form-select-sm w-auto" value={metric}
                onChange={(e) => setMetric(e.target.value)}>
          <option value="bytes">Traffic</option>
          <option value="sessions">Sessions</option>
        </select>
      </div>
  );

  // Buckets of a week and more start at midnight UTC, which is a time of day here.
  return (
      <VizTimeScrubber id="topology-window" start={start} size={size} buckets={buckets} classes={CLASSES}
                       timeWindow={timeWindow} setTimeWindow={setTimeWindow} onApply={onApply}
                       tooltip={tooltip} controls={controls} datesOnly={false}
                       footer={(max) => max > 0
                           ? "Tallest bar: " + (metric === "bytes" ? formatBytes(max) : formatCount(max) + " sessions") + " in " + formatDurationMs(size)
                           : null} />
  );

}
