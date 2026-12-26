import React from "react";
import HeatmapWaterfallChart from "../../../widgets/charts/HeatmapWaterfallChart";
import SignalLegendHelper from "../../../widgets/charts/SignalLegendHelper";

const TRACK_LINE = {color: "#ff0000", dash: "dashdot", width: 2};

const line = (x0, x1, y0, y1) => {
  return {type: "line", visible: true, x0: x0, x1: x1, y0: y0, y1: y1, line: TRACK_LINE};
}

function SignalTrackWaterfallChart(props) {

  const waterfall = props.waterfall;
  const height = props.height;

  const y = waterfall.y.map((timestamp) => new Date(timestamp));

  const shapes = [];
  (waterfall.tracks ? waterfall.tracks : []).forEach((track) => {
    track.periods.forEach((period) => {
      const start = new Date(period.start);
      const end = new Date(period.end);

      shapes.push(line(track.min_signal, track.min_signal, start, end));
      shapes.push(line(track.max_signal, track.max_signal, start, end));

      if (y.length > 0 && end.getTime() !== y[y.length-1].getTime()) {
        shapes.push(line(track.min_signal, track.max_signal, end, end));
      }

      if (y.length > 0 && start.getTime() !== y[0].getTime()) {
        shapes.push(line(track.min_signal, track.max_signal, start, start));
      }
    });
  });

  return (
      <HeatmapWaterfallChart
          height={height}
          xaxistitle="Signal Strength (dBm)"
          yaxistitle="Time"
          hovertemplate="Signal Strength: %{x} dBm, %{z} frames at %{y}<extra></extra>"
          annotations={SignalLegendHelper.DEFAULT}
          data={{z: waterfall.z, x: waterfall.x, y: y}}
          layers={{shapes: shapes}} />
  )

}

export default SignalTrackWaterfallChart;
