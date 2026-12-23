import React, {useContext, useEffect, useState} from "react";
import RemoteTooMuchData from "../shared/RemoteTooMuchData";
import {TOO_MUCH_DATA} from "../../../../services/ethernet/RemoteSessionService";
import {NOT_AVAILABLE} from "../shared/RemoteValues";
import numeral from "numeral";
import moment from "moment/moment";
import {TapContext} from "../../../../App";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../../misc/Paginator";
import FullCopy from "../../../shared/FullCopy";
import UDPSessionLink from "../../shared/UDPSessionLink";
import {formatDurationMs} from "../../../../util/Tools";
import RDPService from "../../../../services/ethernet/RDPService";
import {udpHandshakeTitle, udpLinkMethodTitle} from "./RDPUdpTransportLabels";

const rdpService = new RDPService();


export default function RDPUdpTransportsCard({sessionId}) {

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [organizationId, tenantId] = useSelectedTenant();

  const [data, setData] = useState(null);

  const perPage = 10;
  const [page, setPage] = useState(1);

  useEffect(() => {
    setPage(1);
  }, [sessionId, organizationId, tenantId, selectedTaps]);

  useEffect(() => {
    let current = true;
    setData(null);

    rdpService.findUdpTransportsOfSession(sessionId, organizationId, tenantId, selectedTaps, perPage,
        (page-1)*perPage, (transports) => current && setData(transports));

    return () => {
      current = false;
    }
  }, [sessionId, organizationId, tenantId, selectedTaps, page]);

  const table = () => {
    if (!data) {
      return <GenericWidgetLoadingSpinner height={75} />
    }

    if (data === TOO_MUCH_DATA) {
      return <RemoteTooMuchData />
    }

    if (data.transports.length === 0) {
      return <div className="mb-0 alert alert-info">No UDP transports recorded for this session by the selected taps.</div>
    }

    return (
        <React.Fragment>
          <table className="table table-sm table-hover table-striped mb-4">
            <thead>
            <tr>
              <th>UDP Session</th>
              <th>Mode</th>
              <th>Handshake</th>
              <th>Version</th>
              <th>Client Port</th>
              <th>Server Port</th>
              <th>Upstream MTU</th>
              <th>Downstream MTU</th>
              <th>Matched By</th>
              <th>Bytes</th>
              <th>Duration</th>
              <th>Established At</th>
            </tr>
            </thead>
            <tbody>
            {data.transports.map((transport) => (
                <tr key={transport.udp_session_key}>
                  <td><UDPSessionLink sessionId={transport.udp_session_key} startTime={transport.established_at} /></td>
                  <td>{transport.mode ? transport.mode : NOT_AVAILABLE}</td>
                  <td>{udpHandshakeTitle(transport.handshake)}</td>
                  <td>{transport.version !== null ? transport.version : NOT_AVAILABLE}</td>
                  <td>{transport.client_port}</td>
                  <td>{transport.server_port}</td>
                  <td>{transport.upstream_mtu}</td>
                  <td>{transport.downstream_mtu}</td>
                  <td>{udpLinkMethodTitle(transport.link_method)}</td>
                  <td>
                    <FullCopy shortValue={numeral(transport.bytes_count).format("0,0b")} fullValue={transport.bytes_count} />
                  </td>
                  <td>
                    <FullCopy shortValue={formatDurationMs(transport.duration_ms)} fullValue={transport.duration_ms} />
                  </td>
                  <td>{moment(transport.established_at).format()}</td>
                </tr>
            ))}
            </tbody>
          </table>

          <Paginator itemCount={data.total} perPage={perPage} setPage={setPage} page={page} />
        </React.Fragment>
    )
  }

  return (
      <div className="card">
        <div className="card-body">
          <CardTitleWithControls title="UDP Transports" helpLink="https://go.nzyme.org/ethernet-rdp-udp" />

          {table()}
        </div>
      </div>
  )

}
