import React from "react";
import {Link} from "react-router-dom";
import GenericConnectionStatus from "../../shared/GenericConnectionStatus";
import numeral from "numeral";
import {formatDurationMs} from "../../../../util/Tools";
import moment from "moment/moment";
import FilterValueIcon from "../../../shared/filtering/FilterValueIcon";
import FullCopy from "../../../shared/FullCopy";
import FullCopyShortenedId from "../../../shared/FullCopyShortenedId";
import ApiRoutes from "../../../../util/ApiRoutes";
import RemoteSessionEndpointCells from "../shared/RemoteSessionEndpointCells";
import RemoteAccessFieldValue from "./RemoteAccessFieldValue";

export default function RemoteAccessSessionsTableRow({protocol, columns, session, setFilters}) {

  const filter = (field, value) => {
    return <FilterValueIcon setFilters={setFilters} fields={protocol.filterFields} field={field} value={value} />
  }

  return (
      <tr>
        <td>
          <Link to={ApiRoutes.ETHERNET.REMOTE.PROTOCOL.SESSION_DETAILS(protocol.id, session.session_key)}>
            <FullCopyShortenedId value={session.session_key} />
          </Link>

          {filter("session_key", session.session_key)}
        </td>
        <RemoteSessionEndpointCells address={session.client} side="client" fields={protocol.filterFields} setFilters={setFilters} />
        <RemoteSessionEndpointCells address={session.server} side="server" fields={protocol.filterFields} setFilters={setFilters} />
        {columns.map((field) => (
            <td key={field.name}>
              <RemoteAccessFieldValue field={field} value={session.attributes[field.name]} short />

              {filter(field.name, session.attributes[field.name])}
            </td>
        ))}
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
