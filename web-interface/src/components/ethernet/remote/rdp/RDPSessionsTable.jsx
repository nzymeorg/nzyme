import React, {useContext, useEffect, useState} from "react";
import RemoteTooMuchData from "../shared/RemoteTooMuchData";
import {TOO_MUCH_DATA} from "../../../../services/ethernet/RemoteSessionService";
import {TapContext} from "../../../../App";
import RDPService from "../../../../services/ethernet/RDPService";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../../misc/Paginator";
import RDPSessionsTableRow from "./RDPSessionsTableRow";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import ColumnSorting from "../../../shared/ColumnSorting";
import numeral from "numeral";

const rdpService = new RDPService();

export default function RDPSessionsTable({timeRange, filters, setFilters, revision}) {

  const [organizationId, tenantId] = useSelectedTenant();

  const [orderColumn, setOrderColumn] = useState("established_at");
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

    rdpService.findAllSessions(organizationId, tenantId, timeRange, filters, orderColumn, orderDirection, selectedTaps,
        perPage, (page-1)*perPage, (sessions) => current && setData(sessions));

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

  if (data.sessions.length === 0) {
    return <div className="mb-0 alert alert-info">No RDP sessions were observed during selected time range.</div>
  }

  return (
      <React.Fragment>
        <strong>Total:</strong> {numeral(data.total).format("0,0")}

        <table className="table table-sm table-hover table-striped mb-4 mt-3">
          <thead>
          <tr>
            <th>Session ID {columnSorting("session_id")}</th>
            <th>Client Address {columnSorting("client_address")}</th>
            <th>Client MAC {columnSorting("client_mac")}</th>
            <th className="hide-narrow">Cookie {columnSorting("cookie")}</th>
            <th>Server Address {columnSorting("server_address")}</th>
            <th>Server MAC {columnSorting("server_mac")}</th>
            <th>Negotiation {columnSorting("negotiation")}</th>
            <th className="hide-narrow">Security Protocol {columnSorting("security_protocol")}</th>
            <th className="hide-narrow">UDP Transport {columnSorting("udp_transport")}</th>
            <th>Status {columnSorting("connection_status")}</th>
            <th>Bytes {columnSorting("bytes_count")}</th>
            <th>Duration {columnSorting("duration")}</th>
            <th>Established At {columnSorting("established_at")}</th>
          </tr>
          </thead>
          <tbody>
          {data.sessions.map((session) => {
            return <RDPSessionsTableRow session={session} key={session.tcp_session_key} setFilters={setFilters} />
          })}
          </tbody>
        </table>

        <Paginator itemCount={data.total} perPage={perPage} setPage={setPage} page={page} />
      </React.Fragment>
  )

}
