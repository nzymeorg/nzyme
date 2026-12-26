import React, {useContext, useEffect, useState} from "react";
import NdpService from "../../../../services/ethernet/NdpService";
import {DEFAULT_LIMIT} from "../../../widgets/LimitSelector";
import {TapContext} from "../../../../App";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import ThreeColumnHistogram from "../../../widgets/histograms/ThreeColumnHistogram";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import LoadError from "../../../shared/LoadError";
import FilterValueIcon from "../../../shared/filtering/FilterValueIcon";
import {NDP_ROUTER_ADVERTISEMENT_FILTER_FIELDS} from "./NDPFilterFields";

const ndpService = new NdpService();

export default function NDPRoutersHistogram({timeRange, filters, setFilters, revision}) {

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
    ndpService.getRouters(organizationId, tenantId, timeRange, filters, orderColumn, orderDirection, selectedTaps, limit,
        0, (response) => { if (!controller.signal.aborted) setData(response) },
        (failure) => { if (!controller.signal.aborted) setError(failure) },
        controller.signal);

    return () => controller.abort();
  }, [organizationId, tenantId, orderColumn, orderDirection, selectedTaps, limit, filters, timeRange, revision])

  if (error) {
    return <LoadError error={error} name="table" className="mt-2" />
  }

  if (!data) {
    return <GenericWidgetLoadingSpinner height={300} />
  }

  if (data.total === 0) {
    return <div className="alert alert-info mb-0 mt-2">No router advertisements recorded.</div>
  }

  const otherSender = (row) => {
    const sender = row.column_three.metadata ? row.column_three.metadata.other_sender : null;
    if (!sender) {
      return null;
    }

    return (
        <span className="d-block text-danger" title="Sent from another MAC address than the one the advertisement names.">
          sent from <span className="machine-data">{sender}</span>{' '}
          <FilterValueIcon setFilters={setFilters}
                           fields={NDP_ROUTER_ADVERTISEMENT_FILTER_FIELDS}
                           field="sender_mac"
                           value={sender} />
        </span>
    )
  }

  return <ThreeColumnHistogram data={data}
                               columnTitles={["Router MAC", "Router Address", "Advertisements"]}
                               columnFilterElements={[
                                 {field: "source_mac", fields: NDP_ROUTER_ADVERTISEMENT_FILTER_FIELDS, setFilters: setFilters},
                                 {field: "source_address", valueSubField: "address", fields: NDP_ROUTER_ADVERTISEMENT_FILTER_FIELDS, setFilters: setFilters},
                                 null
                               ]}
                               columnPivotElements={[otherSender]}
                               customChartMarginLeft={110}
                               chartAutoMarginLeft={true}
                               chartAxisTitle="Advertisements"
                               orderColumn={orderColumn}
                               setOrderColumn={setOrderColumn}
                               orderDirection={orderDirection}
                               setOrderDirection={setOrderDirection}
                               limit={limit}
                               setLimit={setLimit} />

}
