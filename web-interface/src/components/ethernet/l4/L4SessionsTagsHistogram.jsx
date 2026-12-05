import React, {useContext, useEffect, useState} from "react";
import L4Service from "../../../services/ethernet/L4Service";
import {DEFAULT_LIMIT} from "../../widgets/LimitSelector";
import {TapContext} from "../../../App";
import GenericWidgetLoadingSpinner from "../../widgets/GenericWidgetLoadingSpinner";
import {L4_SESSIONS_FILTER_FIELDS} from "./L4SessionFilterFields";
import ThreeColumnHistogram from "../../widgets/histograms/ThreeColumnHistogram";

const l4Service = new L4Service();

export default function L4SessionsTagsHistogram({filters, setFilters, timeRange, revision}) {

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [limit, setLimit] = useState(DEFAULT_LIMIT);
  const [orderColumn, setOrderColumn] = useState("value1");
  const [orderDirection, setOrderDirection] = useState("DESC");
  const [data, setData] = useState(null);

  useEffect(() => {
    let current = true;

    setData(null);
    l4Service.getSessionTagsHistogram(selectedTaps, filters, timeRange, orderColumn, orderDirection, limit, 0,
        (response) => { if (current) setData(response) });

    return () => { current = false };
  }, [selectedTaps, limit, orderColumn, orderDirection, filters, timeRange, revision])

  if (!data) {
    return <GenericWidgetLoadingSpinner height={300} />
  }

  if (data.total === 0) {
    return (
        <div className="alert alert-info mb-0 mt-2">
          No tagged sessions matching filters recorded.
        </div>
    )
  }

  return <ThreeColumnHistogram data={data}
                               columnFilterElements={[
                                 {field: "tags", fields: L4_SESSIONS_FILTER_FIELDS, setFilters: setFilters},
                                 null,
                                 null
                               ]}
                               columnTitles={["Tag", "Sessions", "Traffic"]}
                               orderColumn={orderColumn}
                               setOrderColumn={setOrderColumn}
                               orderDirection={orderDirection}
                               setOrderDirection={setOrderDirection}
                               orderColumnOneIsKey={true}
                               customChartColumnValue={orderColumn === "value2" ? "column_three" : "column_two"}
                               chartAxisTitle={orderColumn === "value2" ? "Traffic (Bytes)" : "Sessions"}
                               limit={limit}
                               setLimit={setLimit} />

}
