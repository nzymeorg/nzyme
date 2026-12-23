import React, {useContext, useEffect, useState} from "react";
import RemoteTooMuchData from "../shared/RemoteTooMuchData";
import {TOO_MUCH_DATA} from "../../../../services/ethernet/RemoteSessionService";
import {DEFAULT_LIMIT} from "../../../widgets/LimitSelector";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import {TapContext} from "../../../../App";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import ThreeColumnHistogram from "../../../widgets/histograms/ThreeColumnHistogram";
import SSHService from "../../../../services/ethernet/SSHService";
import {SSH_FILTER_FIELDS} from "./SSHFilterFields";

const sshService = new SSHService();

export default function SSHTopServerTypesHistogram({timeRange, filters, setFilters, revision}) {

  const [organizationId, tenantId] = useSelectedTenant();

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [limit, setLimit] = useState(DEFAULT_LIMIT);
  const [histogram, setHistogram] = useState(null);

  const [orderColumn, setOrderColumn] = useState("value1");
  const [orderDirection, setOrderDirection] = useState("DESC");

  useEffect(() => {
    setHistogram(null);

    sshService.getTopServerTypesHistogram(
      setHistogram, organizationId, tenantId, timeRange, orderColumn, orderDirection, limit, 0, filters, selectedTaps
    );
  }, [selectedTaps, organizationId, tenantId, limit, timeRange, filters, orderColumn, orderDirection, revision]);

  if (!histogram) {
    return <LoadingSpinner />
  }

  if (histogram === TOO_MUCH_DATA) {
    return <RemoteTooMuchData />
  }

  if (histogram.total === 0) {
    return (
      <div className="alert alert-info mb-0 mt-2">
        No SSH sessions recorded.
      </div>
    )
  }

  return <ThreeColumnHistogram data={histogram}
                               columnTitles={["Server Type", "Sessions", "Bytes Exchanged"]}
                               columnFilterElements={[
                                 {field: "server_version_software", metadataField: "software", fields: SSH_FILTER_FIELDS, setFilters: setFilters},
                                 null, null
                               ]}
                               orderColumn={orderColumn}
                               setOrderColumn={setOrderColumn}
                               orderDirection={orderDirection}
                               setOrderDirection={setOrderDirection}
                               orderColumnOneIsKey={true}
                               limit={limit}
                               setLimit={setLimit} />

}