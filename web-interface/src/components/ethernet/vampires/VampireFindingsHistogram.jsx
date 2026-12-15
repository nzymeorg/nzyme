import React, {useEffect, useState} from "react";
import GenericWidgetLoadingSpinner from "../../widgets/GenericWidgetLoadingSpinner";
import {DEFAULT_LIMIT} from "../../widgets/LimitSelector";
import ThreeColumnHistogram from "../../widgets/histograms/ThreeColumnHistogram";
import DeviceRecognitionService from "../../../services/ethernet/DeviceRecognitionService";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import {VAMPIRE_FILTER_FIELDS} from "./VampireFilterFields";

const deviceRecognitionService = new DeviceRecognitionService();

export default function VampireFindingsHistogram({kind, timeRange, filters, setFilters, revision}) {

  const [organizationId, tenantId] = useSelectedTenant();

  const [limit, setLimit] = useState(DEFAULT_LIMIT);
  const [histogram, setHistogram] = useState(null);

  useEffect(() => {
    let current = true;

    setHistogram(null);
    deviceRecognitionService.getVampireFindingsHistogram(kind, organizationId, tenantId, timeRange, filters, limit, 0,
      (response) => {
        if (current) {
          setHistogram(response);
        }
      });

    return () => { current = false; }
  }, [kind, timeRange, filters, organizationId, tenantId, revision, limit]);

  if (histogram === null) {
    return <GenericWidgetLoadingSpinner height={300}/>
  }

  if (histogram.total === 0) {
    return (
      <div className="alert alert-info mb-0 mt-2">
        No vampires found.
      </div>
    )
  }

  return <ThreeColumnHistogram data={histogram}
                               columnTitles={["Asset", "Vampire", kind === "newest" ? "First Recognized" : "Last Seen"]}
                               columnFilterElements={[
                                 {field: "mac", fields: VAMPIRE_FILTER_FIELDS, setFilters: setFilters},
                                 {field: "vampire", fields: VAMPIRE_FILTER_FIELDS, setFilters: setFilters},
                                 null
                               ]}
                               customChartMarginLeft={250}
                               limit={limit}
                               setLimit={setLimit} />
}
