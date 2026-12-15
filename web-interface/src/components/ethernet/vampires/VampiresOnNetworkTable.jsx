import React from "react";
import moment from "moment";
import Paginator from "../../misc/Paginator";
import ColumnSorting from "../../shared/ColumnSorting";
import FilterValueIcon from "../../shared/filtering/FilterValueIcon";
import EthernetMacAddress from "../../shared/context/macs/EthernetMacAddress";
import ApiRoutes from "../../../util/ApiRoutes";
import {recognitionEndReasonTitle} from "../assets/details/AssetProfileHelpers";
import DeviceDefinitionLink from "../assets/recognition/DeviceDefinitionLink";
import {VAMPIRE_FILTER_FIELDS} from "./VampireFilterFields";

const ALERTING = {
  ALERTING: {title: "On", className: "text-success"},
  OFF: {title: "Off", className: "text-danger"},
  OUT_OF_SCOPE: {title: "Off for the segments of this asset", className: "text-danger"},
  EXCLUDED: {title: "Excluded", className: "text-warning"}
};

const time = (timestamp) => <span title={moment(timestamp).format()}>{moment(timestamp).fromNow()}</span>;

export default function VampiresOnNetworkTable({vampires, setFilters, page, setPage, perPage, orderColumn,
                                                setOrderColumn, orderDirection, setOrderDirection}) {

  if (vampires.vampires.length === 0) {
    return (
      <div className="alert alert-info mb-0">
        No vampire was found on the network in the selected time range that matches the filters.
      </div>
    )
  }

  const sorting = (column) => (
    <ColumnSorting thisColumn={column}
                   orderColumn={orderColumn}
                   setOrderColumn={setOrderColumn}
                   orderDirection={orderDirection}
                   setOrderDirection={setOrderDirection} />
  );

  const filter = (field, value) => (
    <FilterValueIcon setFilters={setFilters} fields={VAMPIRE_FILTER_FIELDS} field={field} value={value} />
  );

  const status = (v) => {
    if (!v.ended_at) {
      return "Recognized"
    }

    return (
      <span title={moment(v.ended_at).format()}>
        Ended <span className="text-muted">({recognitionEndReasonTitle(v.end_reason)})</span>
      </span>
    )
  }

  const alerting = (v) => {
    const state = v.alerting ? ALERTING[v.alerting] || {title: v.alerting, className: ""} : null;
    return state ? <span className={state.className}>{state.title}</span> : <span className="text-muted">None</span>
  }

  return (
    <React.Fragment>
      <table className="table table-sm table-hover table-striped">
        <thead>
        <tr>
          <th>Asset {sorting("mac")}</th>
          <th>Name</th>
          <th>Hostname</th>
          <th>Vampire {sorting("vampire")}</th>
          <th>Category {sorting("category")}</th>
          <th>First Recognized {sorting("first_seen")}</th>
          <th>Last Seen {sorting("last_seen")}</th>
          <th>Status</th>
          <th>Alerting</th>
        </tr>
        </thead>
        <tbody>
        {vampires.vampires.map((v) => {
          return (
            <tr key={v.uuid}>
              <td>
                <EthernetMacAddress addressWithContext={v.mac}
                                    href={v.asset_uuid ? ApiRoutes.ETHERNET.ASSETS.DETAILS(v.asset_uuid) : undefined}
                                    filterElement={filter("mac", v.mac.address)} />
              </td>
              <td>
                {v.name ? <span className="context-name context-name-asset">{v.name}</span>
                  : <span className="text-muted">None</span>}
              </td>
              <td>
                {v.hostname
                  ? <span className="text-break">{v.hostname}{filter("hostname", v.hostname)}</span>
                  : <span className="text-muted">None</span>}
              </td>
              <td>
                <DeviceDefinitionLink id={v.definition.id}
                                      name={v.definition.name}
                                      linked={vampires.available && v.end_reason !== "DEFINITION_REMOVED"} />
                {filter("vampire", v.definition.name)}
              </td>
              <td>{v.category.name}{filter("category", v.category.name)}</td>
              <td>{time(v.first_recognized_at)}</td>
              <td>{time(v.last_seen)}</td>
              <td>{status(v)}{filter("is_recognized", v.ended_at ? "false" : "true")}</td>
              <td>{alerting(v)}</td>
            </tr>
          )
        })}
        </tbody>
      </table>

      <Paginator itemCount={vampires.total} perPage={perPage} setPage={setPage} page={page} />
    </React.Fragment>
  )

}
