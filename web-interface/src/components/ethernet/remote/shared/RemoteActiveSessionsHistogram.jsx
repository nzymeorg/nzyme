import React, {useContext, useEffect, useState} from "react";
import RemoteTooMuchData from "./RemoteTooMuchData";
import {TOO_MUCH_DATA} from "../../../../services/ethernet/RemoteSessionService";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import {TapContext} from "../../../../App";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import SimpleLineChart from "../../../widgets/charts/SimpleLineChart";

export default function RemoteActiveSessionsHistogram({service, timeRange, setTimeRange, filters, revision}) {

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [histogram, setHistogram] = useState(null);

  useEffect(() => {
    enableTapSelector(tapContext);

    return () => {
      disableTapSelector(tapContext);
    }
  }, [tapContext]);

  useEffect(() => {
    let current = true;
    setHistogram(null);

    service.getActiveSessionCountHistogram((data) => current && setHistogram(data), timeRange, filters, selectedTaps);

    return () => {
      current = false;
    }
  }, [service, timeRange, filters, selectedTaps, revision]);

  if (histogram === null) {
    return <GenericWidgetLoadingSpinner height={200} />
  }

  if (histogram === TOO_MUCH_DATA) {
    return <RemoteTooMuchData />
  }

  const sorted = {};
  Object.keys(histogram.buckets).sort().forEach((key) => {
    sorted[key] = histogram.buckets[key];
  });

  return <SimpleLineChart
    height={200}
    lineWidth={1}
    bucketSize={histogram.bucket_size_ms}
    data={sorted}
    timeRange={timeRange}
    setTimeRange={setTimeRange} />

}
