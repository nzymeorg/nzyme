import React, {useEffect, useState} from "react";
import LoadingSpinner from "../../misc/LoadingSpinner";
import Dot11Service from "../../../services/Dot11Service";
import HeatmapWaterfallChart from "../../widgets/charts/HeatmapWaterfallChart";
import SignalLegendHelper from "../../widgets/charts/SignalLegendHelper";
import LoadError from "../../shared/LoadError";

const dot11Service = new Dot11Service();

function BSSIDSignalWaterfallChart(props) {

  const HEIGHT = 450;

  const bssid = props.bssid;
  const frequency = props.frequency;
  const timeRange = props.timeRange;
  const tap = props.tap;

  const [waterfall, setWaterfall] = useState(null);
  const [error, setError] = useState(null);

  const formatData = function(data) {
    const yDates = [];

    Object.keys(data.y).forEach(function(point) {
      yDates.push(new Date(data.y[point]));
    });

    return {
      z: data.z,
      x: data.x,
      y: yDates
    };
  }

  useEffect(() => {
    const controller = new AbortController();

    setWaterfall(null);
    setError(null);
    dot11Service.getBSSIDSignalWaterfall(bssid, frequency, timeRange, [tap], setWaterfall, setError, controller.signal);

    return () => controller.abort();
  }, [bssid, frequency, timeRange, tap])

  if (error) {
    return <LoadError error={error} name="signal waterfall" />
  }

  if (!waterfall) {
    return <div style={{height: HEIGHT}}><LoadingSpinner /></div>
  }

  return (
      <React.Fragment>
        <HeatmapWaterfallChart
            height={HEIGHT}
            xaxistitle="Signal Strength (dBm)"
            yaxistitle="Time"
            hovertemplate="Signal Strength: %{x} dBm, %{z} frames at %{y}<extra></extra>"
            annotations={SignalLegendHelper.DEFAULT}
            data={formatData(waterfall)} />
      </React.Fragment>
  )

}

export default BSSIDSignalWaterfallChart;