import React from "react";
import {Link} from "react-router-dom";
import numeral from "numeral";
import {truncate} from "../../../../util/Tools";
import ApiRoutes from "../../../../util/ApiRoutes";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../../misc/Paginator";
import ColumnSorting from "../../../shared/ColumnSorting";
import FilterValueIcon from "../../../shared/filtering/FilterValueIcon";
import {WIFI_DEVICE_DEFINITION_FILTER_FIELDS} from "./DeviceDefinitionFilterFields";

export default function DeviceDefinitionsTable({definitions, failed, filtered, page, setPage, perPage, orderColumn,
                                                 setOrderColumn, orderDirection, setOrderDirection, setFilters}) {

  if (failed) {
    return <div className="alert alert-warning mb-0">The device definitions could not be loaded.</div>
  }

  if (!definitions) {
    return <GenericWidgetLoadingSpinner height={150} />
  }

  if (definitions.total === 0) {
    return (
        <div className="alert alert-info mb-0">
          {filtered ? "No device definitions match the current filters." : "No device definitions."}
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
      <FilterValueIcon setFilters={setFilters} fields={WIFI_DEVICE_DEFINITION_FILTER_FIELDS} field={field} value={value} />
  );

  return (
      <React.Fragment>
        <p className="mb-2 mt-0">
          <strong>Total:</strong> {numeral(definitions.total).format("0,0")}
        </p>

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th>Name {sorting("name")}</th>
            <th>Category {sorting("category")}</th>
            <th>Bandit {sorting("bandit")}</th>
            <th>Rules {sorting("rules")}</th>
            <th>Description</th>
          </tr>
          </thead>
          <tbody>
          {definitions.definitions.map((definition) => {
            return (
                <tr key={definition.id}>
                  <td className="text-break" style={{maxWidth: 320}}>
                    <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.DETAILS(definition.id)}>
                      <bdi>{definition.name}</bdi>
                    </Link>
                  </td>
                  <td className="text-break" style={{maxWidth: 240}}>
                    {definition.category ?
                        <React.Fragment><bdi>{definition.category}</bdi>{filter("category", definition.category)}</React.Fragment>
                        : <span className="text-muted">None</span>}
                  </td>
                  <td>{definition.bandit ? "Yes" : "No"}{filter("bandit", definition.bandit ? "true" : "false")}</td>
                  <td>{numeral(definition.rule_count).format("0,0")}</td>
                  <td className="text-break">
                    {definition.description ? truncate(definition.description, 200, true)
                        : <span className="text-muted">No description.</span>}
                  </td>
                </tr>
            )
          })}
          </tbody>
        </table>

        <Paginator itemCount={definitions.total} perPage={perPage} setPage={setPage} page={page} />
      </React.Fragment>
  )

}
