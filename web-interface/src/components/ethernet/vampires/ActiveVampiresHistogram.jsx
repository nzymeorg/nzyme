import React, {useEffect, useState} from "react";
import GenericWidgetLoadingSpinner from "../../widgets/GenericWidgetLoadingSpinner";
import SimpleLineChart from "../../widgets/charts/SimpleLineChart";
import DeviceRecognitionService from "../../../services/ethernet/DeviceRecognitionService";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";

const deviceRecognitionService = new DeviceRecognitionService();

export default function ActiveVampiresHistogram({timeRange, setTimeRange, revision}) {

  const [organizationId, tenantId] = useSelectedTenant();

  const [histogram, setHistogram] = useState(null);

  useEffect(() => {
    let current = true;

    setHistogram(null);
    deviceRecognitionService.getActiveVampiresHistogram(organizationId, tenantId, timeRange, (response) => {
      if (current) {
        setHistogram(response);
      }
    });

    return () => { current = false; }
  }, [timeRange, organizationId, tenantId, revision]);

  if (histogram === null) {
    return <GenericWidgetLoadingSpinner height={200} />
  }

  const sorted = {};
  Object.keys(histogram).sort().forEach((bucket) => { sorted[bucket] = histogram[bucket]; });

  // From zero: the automatic range starts at the lowest count, where a single vampire lies on the axis.
  const highest = Math.max(1, ...Object.values(sorted));

  return <SimpleLineChart height={200}
                          lineWidth={1}
                          yRange={[0, highest*1.1]}
                          data={sorted}
                          timeRange={timeRange}
                          setTimeRange={setTimeRange} />

}
