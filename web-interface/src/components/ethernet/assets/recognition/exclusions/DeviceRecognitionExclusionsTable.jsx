import React from "react";
import {Link} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import LoadingSpinner from "../../../../misc/LoadingSpinner";
import Paginator from "../../../../misc/Paginator";
import ColumnSorting from "../../../../shared/ColumnSorting";
import FilterValueIcon from "../../../../shared/filtering/FilterValueIcon";
import ApiRoutes from "../../../../../util/ApiRoutes";
import DeviceRecognitionExclusionCriteria, {DeviceRecognitionExclusionDevices} from "./DeviceRecognitionExclusionCriteria";
import {effectTitle} from "./DeviceRecognitionExclusionForm";

export default function DeviceRecognitionExclusionsTable({exclusions, page, setPage, perPage, orderColumn,
                                                           setOrderColumn, orderDirection, setOrderDirection,
                                                           filterFields, setFilters}) {

  if (!exclusions) {
    return <LoadingSpinner />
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

  if (exclusions.exclusions.length === 0) {
    return (
      <div className="alert alert-info mb-0">
        No exclusions match the current filters.
      </div>
    )
  }

  return (
    <React.Fragment>
      <table className="table table-sm table-hover table-striped">
        <thead>
        <tr>
          <th>Name {columnSorting("name")}</th>
          <th>Effect {columnSorting("effect")}</th>
          <th>Criteria {columnSorting("mac")}</th>
          <th>Devices</th>
          <th>Status {columnSorting("enabled")}</th>
          <th>Times Applied {columnSorting("match_count")}</th>
          <th>Last Matched {columnSorting("last_matched_at")}</th>
          <th>Created {columnSorting("created_at")}</th>
        </tr>
        </thead>
        <tbody>
        {exclusions.exclusions.map((exclusion) => {
          return (
            <tr key={exclusion.uuid}>
              <td>
                <Link to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.DETAILS(exclusion.uuid)}>{exclusion.name}</Link>{' '}
                {filterIcon("name", exclusion.name)}
              </td>
              <td>
                {effectTitle(exclusion.effect)}{' '}
                {filterIcon("effect", exclusion.effect)}
              </td>
              <td>
                <DeviceRecognitionExclusionCriteria exclusion={exclusion} />{' '}
                {exclusion.mac ? filterIcon("mac", exclusion.mac) : null}{' '}
                {exclusion.address_cidr ? filterIcon("address_cidr", exclusion.address_cidr) : null}
              </td>
              <td><DeviceRecognitionExclusionDevices exclusion={exclusion} /></td>
              <td>
                {exclusion.enabled ? "Enabled" : <span className="text-warning">Disabled</span>}{' '}
                {filterIcon("enabled", exclusion.enabled ? "true" : "false")}
              </td>
              <td>{numeral(exclusion.match_count).format("0,0")}</td>
              <td>
                {exclusion.last_matched_at ?
                  <span title={moment(exclusion.last_matched_at).format()}>{moment(exclusion.last_matched_at).fromNow()}</span>
                  : <span className="text-muted">Never</span>}
              </td>
              <td title={moment(exclusion.created_at).format()}>{moment(exclusion.created_at).fromNow()}</td>
            </tr>
          )
        })}
        </tbody>
      </table>

      <Paginator itemCount={exclusions.total} perPage={perPage} setPage={setPage} page={page} />
    </React.Fragment>
  )

}
