import React from "react";
import {Link} from "react-router-dom";
import GenericConnectionStatus from "../../shared/GenericConnectionStatus";
import numeral from "numeral";
import {formatDurationMs, truncate} from "../../../../util/Tools";
import moment from "moment/moment";
import {VNC_FILTER_FIELDS} from "./VNCFilterFields";
import FilterValueIcon from "../../../shared/filtering/FilterValueIcon";
import FullCopy from "../../../shared/FullCopy";
import FullCopyShortenedId from "../../../shared/FullCopyShortenedId";
import ApiRoutes from "../../../../util/ApiRoutes";
import RemoteSessionEndpointCells from "../shared/RemoteSessionEndpointCells";
import VNCAuthentication from "./VNCAuthentication";

export default function VNCSessionsTableRow({session, setFilters}) {

  const filter = (field, value) => {
    return <FilterValueIcon setFilters={setFilters} fields={VNC_FILTER_FIELDS} field={field} value={value} />
  }

  return (
      <tr>
        <td>
          <Link to={ApiRoutes.ETHERNET.REMOTE.VNC.SESSION_DETAILS(session.tcp_session_key)}>
            <FullCopyShortenedId value={session.tcp_session_key} />
          </Link>

          {filter("session_key", session.tcp_session_key)}
        </td>
        <RemoteSessionEndpointCells address={session.client} side="client" fields={VNC_FILTER_FIELDS} setFilters={setFilters} />
        <RemoteSessionEndpointCells address={session.server} side="server" fields={VNC_FILTER_FIELDS} setFilters={setFilters} />
        <td className="hide-narrow" title={session.security_type}>
          {session.security_type ? truncate(session.security_type, 20, false) : <span className="text-muted">n/a</span>}

          {filter("security_type", session.security_type)}
        </td>
        <td>
          <VNCAuthentication authentication={session.authentication} />

          {filter("authentication", session.authentication)}
        </td>
        <td className="hide-narrow" title={session.desktop_name}>
          {session.desktop_name ? truncate(session.desktop_name, 20, false) : <span className="text-muted">n/a</span>}

          {filter("desktop_name", session.desktop_name)}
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
