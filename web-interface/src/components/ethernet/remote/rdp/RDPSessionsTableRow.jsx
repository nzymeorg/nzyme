import React from "react";
import {Link} from "react-router-dom";
import GenericConnectionStatus from "../../shared/GenericConnectionStatus";
import numeral from "numeral";
import {formatDurationMs, truncate} from "../../../../util/Tools";
import moment from "moment/moment";
import {RDP_FILTER_FIELDS} from "./RDPFilterFields";
import FilterValueIcon from "../../../shared/filtering/FilterValueIcon";
import FullCopy from "../../../shared/FullCopy";
import FullCopyShortenedId from "../../../shared/FullCopyShortenedId";
import ApiRoutes from "../../../../util/ApiRoutes";
import RemoteSessionEndpointCells from "../shared/RemoteSessionEndpointCells";

export default function RDPSessionsTableRow({session, setFilters}) {

  const filter = (field, value) => {
    return <FilterValueIcon setFilters={setFilters} fields={RDP_FILTER_FIELDS} field={field} value={value} />
  }

  return (
      <tr>
        <td>
          <Link to={ApiRoutes.ETHERNET.REMOTE.RDP.SESSION_DETAILS(session.tcp_session_key)}>
            <FullCopyShortenedId value={session.tcp_session_key} />
          </Link>

          {filter("session_key", session.tcp_session_key)}
        </td>
        <RemoteSessionEndpointCells address={session.client} side="client" fields={RDP_FILTER_FIELDS} setFilters={setFilters} />
        <td className="hide-narrow" title={session.cookie}>
          {session.cookie ? truncate(session.cookie, 30, false) : <span className="text-muted">n/a</span>}

          {filter("cookie", session.cookie)}
        </td>
        <RemoteSessionEndpointCells address={session.server} side="server" fields={RDP_FILTER_FIELDS} setFilters={setFilters} />
        <td>
          {session.negotiation}

          {filter("negotiation", session.negotiation)}
        </td>
        <td className="hide-narrow" title={session.security_protocol}>
          {session.security_protocol ? truncate(session.security_protocol, 20, false) : <span className="text-muted">n/a</span>}

          {filter("security_protocol", session.security_protocol)}
        </td>
        <td className="hide-narrow">
          {session.udp_transport ? session.udp_transport : <span className="text-muted">None</span>}

          {filter("udp_transport", session.udp_transport)}
        </td>
        <td>
          <GenericConnectionStatus status={session.connection_status} style="icon" />

          {filter("connection_status", session.connection_status)}
        </td>
        <td>
          <FullCopy shortValue={numeral(session.bytes_count).format("0,0b")} fullValue={session.bytes_count} />

          {filter("bytes_count", session.bytes_count)}
        </td>
        <td>
          <FullCopy shortValue={formatDurationMs(session.duration_ms)} fullValue={session.duration_ms} />

          {filter("duration", session.duration_ms)}
        </td>
        <td>{moment(session.established_at).format()}</td>
      </tr>
  )

}
