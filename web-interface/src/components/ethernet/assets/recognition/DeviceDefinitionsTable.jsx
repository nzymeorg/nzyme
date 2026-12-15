import React from "react";
import {Link} from "react-router-dom";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import Paginator from "../../../misc/Paginator";
import ApiRoutes from "../../../../util/ApiRoutes";
import ColumnSorting from "../../../shared/ColumnSorting";
import FilterValueIcon from "../../../shared/filtering/FilterValueIcon";
import {DefinitionRecognitionSwitch} from "./RecognitionSwitch";
import RecognizedAssetsLink from "./RecognizedAssetsLink";
import {DEVICE_DEFINITION_FILTER_FIELDS} from "./DeviceDefinitionFilterFields";

export default function DeviceDefinitionsTable({definitions, page, setPage, perPage, orderColumn, setOrderColumn,
                                                orderDirection, setOrderDirection, setFilters, organizationId,
                                                tenantId, onChanged}) {

  if (!definitions) {
    return <LoadingSpinner />
  }

  if (definitions.definitions.length === 0) {
    return (
      <div className="alert alert-info mb-0">
        No device definitions match the current filters.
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
    <FilterValueIcon setFilters={setFilters} fields={DEVICE_DEFINITION_FILTER_FIELDS} field={field} value={value} />
  );

  return (
    <React.Fragment>
      <table className="table table-sm table-hover table-striped">
        <thead>
        <tr>
          <th>Name {sorting("name")}</th>
          <th>Category {sorting("category")}</th>
          <th>Vendor {sorting("vendor")}</th>
          <th>Vampire {sorting("vampire")}</th>
          <th>Recognized Assets {sorting("recognized_assets")}</th>
          <th>Recognition {sorting("recognition")}</th>
        </tr>
        </thead>
        <tbody>
        {definitions.definitions.map((definition) => {
          return (
            <tr key={definition.id}>
              <td>
                <Link to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.DEFINITION_DETAILS(definition.id)}>
                  {definition.name}
                </Link>
              </td>
              <td>{definition.category.name}{filter("category", definition.category.name)}</td>
              <td>
                {definition.vendor
                  ? <React.Fragment>{definition.vendor}{filter("vendor", definition.vendor)}</React.Fragment>
                  : <span className="text-muted">None</span>}
              </td>
              <td>{definition.vampire ? "Yes" : "No"}{filter("is_vampire", definition.vampire ? "true" : "false")}</td>
              <td>
                <RecognizedAssetsLink count={definition.recognized_assets} field="device" value={definition.name} />
              </td>
              <td>
                <DefinitionRecognitionSwitch definition={definition}
                                             organizationId={organizationId}
                                             tenantId={tenantId}
                                             onChanged={onChanged} />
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
