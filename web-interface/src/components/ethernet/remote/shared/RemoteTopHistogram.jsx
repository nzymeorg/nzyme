import React, {useContext, useEffect, useState} from "react";
import RemoteTooMuchData from "./RemoteTooMuchData";
import {TOO_MUCH_DATA} from "../../../../services/ethernet/RemoteSessionService";
import {DEFAULT_LIMIT} from "../../../widgets/LimitSelector";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import {TapContext} from "../../../../App";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import ThreeColumnHistogram from "../../../widgets/histograms/ThreeColumnHistogram";

const MAX_VALUE_LENGTH = 30;

export default function RemoteTopHistogram({service, name, title, valueTitles, filter, fields, emptyMessage, timeRange,
                                            filters, setFilters, revision}) {

  const [organizationId, tenantId] = useSelectedTenant();

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [limit, setLimit] = useState(DEFAULT_LIMIT);
  const [histogram, setHistogram] = useState(null);

  const [orderColumn, setOrderColumn] = useState("value1");
  const [orderDirection, setOrderDirection] = useState("DESC");

  useEffect(() => {
    let current = true;
    setHistogram(null);

    service.getTopHistogram(
      name, (data) => current && setHistogram(data), organizationId, tenantId, timeRange, orderColumn,
      orderDirection, limit, 0, filters, selectedTaps
    );

    return () => {
      current = false;
    }
  }, [service, name, selectedTaps, organizationId, tenantId, limit, timeRange, filters, orderColumn, orderDirection, revision]);

  if (!histogram) {
    return <LoadingSpinner />
  }

  if (histogram === TOO_MUCH_DATA) {
    return <RemoteTooMuchData />
  }

  if (histogram.total === 0) {
    return <div className="alert alert-info mb-0 mt-2">{emptyMessage}</div>
  }

  return <ThreeColumnHistogram data={histogram}
                               columnTitles={[title, ...(valueTitles || ["Sessions", "Bytes Exchanged"])]}
                               columnOneMaxLength={MAX_VALUE_LENGTH}
                               chartAutoMarginLeft={true}
                               columnFilterElements={[{...filter, fields: fields, setFilters: setFilters}, null, null]}
                               orderColumn={orderColumn}
                               setOrderColumn={setOrderColumn}
                               orderDirection={orderDirection}
                               setOrderDirection={setOrderDirection}
                               orderColumnOneIsKey={true}
                               limit={limit}
                               setLimit={setLimit} />

}
