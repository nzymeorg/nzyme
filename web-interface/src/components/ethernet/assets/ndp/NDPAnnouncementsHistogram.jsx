import React, {useContext, useEffect, useState} from "react";
import NdpService from "../../../../services/ethernet/NdpService";
import {DEFAULT_LIMIT} from "../../../widgets/LimitSelector";
import {TapContext} from "../../../../App";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import ThreeColumnHistogram from "../../../widgets/histograms/ThreeColumnHistogram";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import LoadError from "../../../shared/LoadError";
import {NDP_ROUTER_ADVERTISEMENT_FILTER_FIELDS} from "./NDPFilterFields";
import PivotLink from "../../../shared/PivotLink";

const ndpService = new NdpService();

export default function NDPAnnouncementsHistogram({type, columnTitle, filterField, emptyMessage, pivotLink, pivotTitle, timeRange, filters, setFilters, revision}) {

  const [organizationId, tenantId] = useSelectedTenant();

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [limit, setLimit] = useState(DEFAULT_LIMIT);
  const [data, setData] = useState(null);
  const [error, setError] = useState(null);

  const [orderColumn, setOrderColumn] = useState("value2");
  const [orderDirection, setOrderDirection] = useState("DESC");

  useEffect(() => {
    const controller = new AbortController();

    setData(null);
    setError(null);
    ndpService.getAnnouncements(organizationId, tenantId, type, timeRange, filters, orderColumn, orderDirection,
        selectedTaps, limit, 0, (response) => { if (!controller.signal.aborted) setData(response) },
        (failure) => { if (!controller.signal.aborted) setError(failure) },
        controller.signal);

    return () => controller.abort();
  }, [organizationId, tenantId, type, orderColumn, orderDirection, selectedTaps, limit, filters, timeRange, revision])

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
                               columnTitles={[columnTitle, "Routers", "Advertisements"]}
                               columnFilterElements={[
                                 {field: filterField, fields: NDP_ROUTER_ADVERTISEMENT_FILTER_FIELDS, setFilters: setFilters},
                                 null,
                                 null
                               ]}
                               columnPivotElements={pivotLink ? [
                                 (row) => <PivotLink to={pivotLink(row.column_one.value)}
                                                     title={pivotTitle}
                                                     icon={true}
                                                     className="ms-2 small" />
                               ] : []}
                               customChartMarginLeft={110}
                               chartAutoMarginLeft={true}
                               customChartColumnValue={orderColumn === "value1" ? "column_two" : "column_three"}
                               chartAxisTitle={orderColumn === "value1" ? "Routers" : "Advertisements"}
                               orderColumn={orderColumn}
                               setOrderColumn={setOrderColumn}
                               orderDirection={orderDirection}
                               setOrderDirection={setOrderDirection}
                               orderColumnOneIsKey={true}
                               limit={limit}
                               setLimit={setLimit} />

}
