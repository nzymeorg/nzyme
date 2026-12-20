import React from "react";
import {Link} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import ApiRoutes from "../../../../../util/ApiRoutes";
import GenericWidgetLoadingSpinner from "../../../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../../../misc/Paginator";
import ColumnSorting from "../../../../shared/ColumnSorting";
import FilterValueIcon from "../../../../shared/filtering/FilterValueIcon";
import {advertisementAnomalyTypeToName} from "../AdvertisementAnomalyTypes";
import AdvertisementExclusionValue from "./AdvertisementExclusionValue";

export default function AdvertisementExclusionsTable({exclusions, page, setPage, perPage, orderColumn, setOrderColumn,
                                                       orderDirection, setOrderDirection, filterFields, setFilters,
                                                       filtered}) {

  if (!exclusions) {
    return <GenericWidgetLoadingSpinner height={150} />
  }

  if (exclusions.total === 0) {
    return (
        <div className="alert alert-info mb-0">
          {filtered ? "No exclusions match the filters." : "No exclusions created."}
        </div>
    )
  }

  const columnSorting = (columnName) => {
    return <ColumnSorting thisColumn={columnName}
                          orderColumn={orderColumn}
                          setOrderColumn={setOrderColumn}
                          orderDirection={orderDirection}
                          setOrderDirection={setOrderDirection} />
  }

  const filterIcon = (field, value) => {
    return <FilterValueIcon setFilters={setFilters} fields={filterFields} field={field} value={value} />
  }

  const matchesKnown = exclusions.exclusions.every((e) => e.match_count !== null && e.match_count !== undefined);

  return (
      <React.Fragment>
        <p className="mb-2 mt-0">
          <strong>Total:</strong> {numeral(exclusions.total).format("0,0")}
        </p>

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th>Name {columnSorting("name")}</th>
            <th>Detection</th>
            <th>Excluded</th>
            <th>Status {columnSorting("enabled")}</th>
            {matchesKnown ?
                <React.Fragment>
                  <th>Matches {columnSorting("match_count")}</th>
                  <th>Last Match {columnSorting("last_matched_at")}</th>
                </React.Fragment> : null}
          </tr>
          </thead>
          <tbody>
          {exclusions.exclusions.map((exclusion) => {
            return (
                <tr key={exclusion.uuid}>
                  <td className="text-break" style={{maxWidth: 360}}>
                    <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.EXCLUSIONS.DETAILS(exclusion.uuid)}>
                      <bdi>{exclusion.name}</bdi>
                    </Link>{" "}
                    {filterIcon("name", exclusion.name)}
                  </td>
                  <td>{advertisementAnomalyTypeToName(exclusion.applies_to)}</td>
                  <td>
                    <AdvertisementExclusionValue exclusion={exclusion} />{" "}
                    {exclusion.bssid ? filterIcon("bssid", exclusion.bssid.mac.address)
                        : filterIcon("fingerprint", exclusion.fingerprint)}
                  </td>
                  <td>
                    {exclusion.enabled ? "Enabled" : <span className="text-warning">Disabled</span>}{" "}
                    {filterIcon("enabled", exclusion.enabled ? "true" : "false")}
                  </td>
                  {matchesKnown ?
                      <React.Fragment>
                        <td>{numeral(exclusion.match_count).format("0,0")}</td>
                        <td>
                          {exclusion.last_matched_at ?
                              <span title={moment(exclusion.last_matched_at).format()}>
                                {moment(exclusion.last_matched_at).fromNow()}
                              </span>
                              : <span className="text-muted">Never</span>}
                        </td>
                      </React.Fragment> : null}
                </tr>
            )
          })}
          </tbody>
        </table>

        <Paginator itemCount={exclusions.total} perPage={perPage} setPage={setPage} page={page} />
      </React.Fragment>
  )

}
