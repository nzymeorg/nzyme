import React from "react";
import {Link} from "react-router-dom";
import numeral from "numeral";
import {truncate} from "../../../util/Tools";
import GenericWidgetLoadingSpinner from "../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../misc/Paginator";
import ColumnSorting from "../../shared/ColumnSorting";
import FilterValueIcon from "../../shared/filtering/FilterValueIcon";
import {BANDIT_DEFINITION_FILTER_FIELDS} from "./BanditDefinitionFilterFields";
import {banditDefinitionLink} from "./BanditLinks";
import {banditSourceToName} from "./BanditSources";

export default function BanditDefinitionsTable({definitions, failed, filtered, page, setPage, perPage, orderColumn,
                                                 setOrderColumn, orderDirection, setOrderDirection, setFilters}) {

  if (failed) {
    return <div className="alert alert-warning mb-0">The bandit definitions could not be loaded.</div>
  }

  if (!definitions) {
    return <GenericWidgetLoadingSpinner height={150} />
  }

  if (definitions.total === 0) {
    return (
        <div className="alert alert-info mb-0">
          {filtered ? "No bandit definitions match the current filters." : "No bandit definitions."}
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
            <th>Source {sorting("source")}</th>
            <th>Status {sorting("enabled")}</th>
            <th>Rules {sorting("rules")}</th>
            <th>Description</th>
          </tr>
          </thead>
          <tbody>
          {definitions.definitions.map((bandit) => {
            return (
                <tr key={bandit.source + ":" + bandit.id}>
                  <td className="text-break" style={{maxWidth: 320}}>
                    <Link to={banditDefinitionLink(bandit.source, bandit.id)}><bdi>{bandit.name}</bdi></Link>
                  </td>
                  <td className="text-break" style={{maxWidth: 240}}>
                    {bandit.category ?
                        <React.Fragment>
                          <bdi>{bandit.category}</bdi>
                          <FilterValueIcon setFilters={setFilters}
                                           fields={BANDIT_DEFINITION_FILTER_FIELDS}
                                           field="category"
                                           value={bandit.category} />
                        </React.Fragment>
                        : <span className="text-muted">None</span>}
                  </td>
                  <td>
                    {banditSourceToName(bandit.source, bandit.source_title)}
                    <FilterValueIcon setFilters={setFilters}
                                     fields={BANDIT_DEFINITION_FILTER_FIELDS}
                                     field="source"
                                     value={bandit.source} />
                  </td>
                  <td>
                    {bandit.enabled ? "Enabled" : <span className="text-warning">Disabled</span>}
                    <FilterValueIcon setFilters={setFilters}
                                     fields={BANDIT_DEFINITION_FILTER_FIELDS}
                                     field="enabled"
                                     value={bandit.enabled ? "true" : "false"} />
                  </td>
                  <td>
                    {bandit.rules.length === 0 ? <span className="text-warning">None</span>
                        : numeral(bandit.rules.length).format("0,0")}
                  </td>
                  <td className="text-break">
                    {bandit.description ? truncate(bandit.description, 200, true)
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
