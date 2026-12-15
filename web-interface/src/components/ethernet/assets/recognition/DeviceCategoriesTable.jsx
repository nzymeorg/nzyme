import React from "react";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import {formatCount} from "../details/AssetProfileHelpers";
import RecognitionSwitch from "./RecognitionSwitch";
import RecognizedAssetsLink from "./RecognizedAssetsLink";
import FilterValueIcon from "../../../shared/filtering/FilterValueIcon";
import {DEVICE_DEFINITION_FILTER_FIELDS} from "./DeviceDefinitionFilterFields";

export default function DeviceCategoriesTable({categories, setFilters, organizationId, tenantId, onChanged}) {

  if (!categories) {
    return <LoadingSpinner />
  }

  if (categories.length === 0) {
    return <div className="alert alert-info mb-0">The device definitions contain no categories.</div>
  }

  return (
    <table className="table table-sm table-hover table-striped mb-0">
      <thead>
      <tr>
        <th>Category</th>
        <th>Description</th>
        <th>Definitions</th>
        <th>Recognized Assets</th>
        <th>Recognition</th>
      </tr>
      </thead>
      <tbody>
      {categories.map((category) => {
        return (
          <tr key={category.id}>
            <td>{category.name}</td>
            <td>{category.description ? category.description : <span className="text-muted">None</span>}</td>
            <td>
              {formatCount(category.definitions)}
              <FilterValueIcon setFilters={setFilters} fields={DEVICE_DEFINITION_FILTER_FIELDS}
                               field="category" value={category.name} />
            </td>
            <td><RecognizedAssetsLink count={category.recognized_assets} field="device_category" value={category.name} /></td>
            <td>
              <RecognitionSwitch category={true}
                                 target={category}
                                 enabled={category.recognition_enabled}
                                 organizationId={organizationId}
                                 tenantId={tenantId}
                                 onChanged={onChanged} />
            </td>
          </tr>
        )
      })}
      </tbody>
    </table>
  )

}
