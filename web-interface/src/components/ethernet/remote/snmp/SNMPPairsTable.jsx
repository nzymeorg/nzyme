import React, {useContext, useEffect, useState} from "react";
import RemoteTooMuchData from "../shared/RemoteTooMuchData";
import {TOO_MUCH_DATA} from "../../../../services/ethernet/RemoteSessionService";
import {TapContext} from "../../../../App";
import SNMPService from "../../../../services/ethernet/SNMPService";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../../misc/Paginator";
import SNMPPairsTableRow from "./SNMPPairsTableRow";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import ColumnSorting from "../../../shared/ColumnSorting";
import numeral from "numeral";

const snmpService = new SNMPService();

export default function SNMPPairsTable({timeRange, filters, setFilters, revision}) {

  const [organizationId, tenantId] = useSelectedTenant();

  const [orderColumn, setOrderColumn] = useState("last_seen");
  const [orderDirection, setOrderDirection] = useState("DESC");

  const [data, setData] = useState(null);

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const perPage = 25;
  const [page, setPage] = useState(1);

  useEffect(() => {
    setPage(1);
  }, [organizationId, tenantId, selectedTaps, timeRange, filters]);

  useEffect(() => {
    let current = true;
    setData(null);

    snmpService.findAllPairs(organizationId, tenantId, timeRange, filters, orderColumn, orderDirection, selectedTaps,
        perPage, (page-1)*perPage, (pairs) => current && setData(pairs));

    return () => {
      current = false;
    }
  }, [organizationId, tenantId, selectedTaps, timeRange, filters, orderColumn, orderDirection, page, revision]);

  const columnSorting = (columnName) => {
    return <ColumnSorting thisColumn={columnName}
                          orderColumn={orderColumn}
                          setOrderColumn={setOrderColumn}
                          orderDirection={orderDirection}
                          setOrderDirection={setOrderDirection} />
  }

  if (!data) {
    return <GenericWidgetLoadingSpinner height={150} />
  }

  if (data === TOO_MUCH_DATA) {
    return <RemoteTooMuchData />
  }

  if (data.pairs.length === 0) {
    return <div className="mb-0 alert alert-info">No SNMP messages were observed during selected time range.</div>
  }

  return (
      <React.Fragment>
        <strong>Total:</strong> {numeral(data.total).format("0,0")}

        <table className="table table-sm table-hover table-striped mb-4 mt-3">
          <thead>
          <tr>
            <th>ID</th>
            <th>Manager Address {columnSorting("manager_address")}</th>
            <th>Manager MAC {columnSorting("manager_mac")}</th>
            <th>Agent Address {columnSorting("agent_address")}</th>
            <th>Agent MAC {columnSorting("agent_mac")}</th>
            <th>Type {columnSorting("type")}</th>
            <th>Version {columnSorting("version")}</th>
            <th>Community / User Name {columnSorting("community_or_user_name")}</th>
            <th>Messages {columnSorting("messages")}</th>
            <th>Last Seen {columnSorting("last_seen")}</th>
          </tr>
          </thead>
          <tbody>
          {data.pairs.map((pair) => {
            return <SNMPPairsTableRow pair={pair} key={pair.pair_key} timeRange={timeRange} setFilters={setFilters} />
          })}
          </tbody>
        </table>

        <Paginator itemCount={data.total} perPage={perPage} setPage={setPage} page={page} />
      </React.Fragment>
  )

}
