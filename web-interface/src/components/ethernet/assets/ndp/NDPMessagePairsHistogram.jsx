import React, {useContext, useEffect, useState} from "react";
import NdpService from "../../../../services/ethernet/NdpService";
import {DEFAULT_LIMIT} from "../../../widgets/LimitSelector";
import {TapContext} from "../../../../App";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import ThreeColumnHistogram from "../../../widgets/histograms/ThreeColumnHistogram";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import LoadError from "../../../shared/LoadError";
import {NDP_FILTER_FIELDS} from "./NDPFilterFields";

const ndpService = new NdpService();

export default function NDPMessagePairsHistogram({messageType, packetsTitle, emptyMessage, timeRange, filters, setFilters, revision}) {

  const [organizationId, tenantId] = useSelectedTenant();

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [limit, setLimit] = useState(DEFAULT_LIMIT);
  const [data, setData] = useState(null);
  const [error, setError] = useState(null);

  const [orderColumn, setOrderColumn] = useState("value3");
  const [orderDirection, setOrderDirection] = useState("DESC");

  useEffect(() => {
    const controller = new AbortController();

    setData(null);
    setError(null);
    ndpService.getMessagePairs(organizationId, tenantId, messageType, timeRange, filters, orderColumn, orderDirection,
        selectedTaps, limit, 0, (response) => { if (!controller.signal.aborted) setData(response) },
        (failure) => { if (!controller.signal.aborted) setError(failure) },
        controller.signal);

    return () => controller.abort();
  }, [organizationId, tenantId, messageType, orderColumn, orderDirection, selectedTaps, limit, filters, timeRange, revision])

  if (error) {
    return <LoadError error={error} name="table" className="mt-2" />
  }

  if (!data) {
    return <GenericWidgetLoadingSpinner height={300} />
  }

  if (data.total === 0) {
    return <div className="alert alert-info mb-0 mt-2">{emptyMessage}</div>
  }

  return <ThreeColumnHistogram data={data}
                               columnTitles={["Neighbor MAC", "Target Address", packetsTitle]}
                               columnFilterElements={[
                                 {field: "neighbor_mac", fields: NDP_FILTER_FIELDS, setFilters: setFilters},
                                 {field: "target_address", valueSubField: "address", fields: NDP_FILTER_FIELDS, setFilters: setFilters},
                                 null
                               ]}
                               customChartMarginLeft={110}
                               chartAutoMarginLeft={true}
                               chartAxisTitle={packetsTitle}
                               orderColumn={orderColumn}
                               setOrderColumn={setOrderColumn}
                               orderDirection={orderDirection}
                               setOrderDirection={setOrderDirection}
                               limit={limit}
                               setLimit={setLimit} />

}
