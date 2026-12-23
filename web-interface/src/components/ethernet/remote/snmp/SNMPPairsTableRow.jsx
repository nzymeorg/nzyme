import React from "react";
import {truncate} from "../../../../util/Tools";
import {NOT_AVAILABLE} from "../shared/RemoteValues";
import {Link} from "react-router-dom";
import numeral from "numeral";
import moment from "moment/moment";
import {SNMP_FILTER_FIELDS} from "./SNMPFilterFields";
import FilterValueIcon from "../../../shared/filtering/FilterValueIcon";
import FullCopyShortenedId from "../../../shared/FullCopyShortenedId";
import ApiRoutes from "../../../../util/ApiRoutes";
import RemoteSessionEndpointCells from "../shared/RemoteSessionEndpointCells";
import {serializeTimeRange} from "../../../shared/timerange/TimeRangeUrl";


export default function SNMPPairsTableRow({pair, timeRange, setFilters}) {

  const filter = (field, value) => {
    return <FilterValueIcon setFilters={setFilters} fields={SNMP_FILTER_FIELDS} field={field} value={value} />
  }

  const text = (field, value) => {
    return (
        <React.Fragment>
          {value ? <span title={value}>{truncate(value, 20, false)}</span> : NOT_AVAILABLE}

          {filter(field, value)}
        </React.Fragment>
    )
  }

  // The counts of a pair are those of a time range, so the details page opens with the one of the list.
  const details = ApiRoutes.ETHERNET.REMOTE.SNMP.PAIR_DETAILS(pair.pair_key)
      + "?tr_timerange=" + encodeURIComponent(JSON.stringify(serializeTimeRange(timeRange)));

  const count = (field, value) => {
    return (
        <React.Fragment>
          {numeral(value).format("0,0")}

          {filter(field, value)}
        </React.Fragment>
    )
  }

  return (
      <tr>
        <td>
          <Link to={details}>
            <FullCopyShortenedId value={pair.pair_key} />
          </Link>

          {filter("pair_key", pair.pair_key)}
        </td>
        <RemoteSessionEndpointCells address={pair.manager} side="manager" hidePort={true} fields={SNMP_FILTER_FIELDS} setFilters={setFilters} />
        <RemoteSessionEndpointCells address={pair.agent} side="agent" hidePort={true} fields={SNMP_FILTER_FIELDS} setFilters={setFilters} />
        <td>{text("type", pair.type)}</td>
        <td>{text("version", pair.version)}</td>
        <td>{pair.version === "3" ? text("user_name", pair.user_name) : text("community", pair.community)}</td>
        <td>{count("messages", pair.messages)}</td>
        <td>{moment(pair.last_seen).format()}</td>
      </tr>
  )

}
