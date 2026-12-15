import React from "react";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import {formatCount} from "../details/AssetProfileHelpers";
import {alertingTitle} from "./DeviceDefinitionHelpers";

const action = (title, onClick) => (
  <a href="#" className="me-3" onClick={(e) => { e.preventDefault(); onClick(); }}>{title}</a>
);

export default function VampireCategoriesTable({categories, canEdit, onSetAlerting, onEditScope}) {

  if (!categories) {
    return <LoadingSpinner />
  }

  const withVampires = categories.filter((category) => category.vampires > 0);

  if (withVampires.length === 0) {
    return <div className="alert alert-info mb-0">The device definitions contain no vampires.</div>
  }

  return (
    <table className="table table-sm table-hover table-striped mb-0">
      <thead>
      <tr>
        <th>Category</th>
        <th>Vampires</th>
        <th>Alerting</th>
        {canEdit ? <th>Actions</th> : null}
      </tr>
      </thead>
      <tbody>
      {withVampires.map((category) => {
        return (
          <tr key={category.id}>
            <td>{category.name}</td>
            <td>{formatCount(category.vampires)}</td>
            <td>
              <span className={category.alerting.enabled ? "text-success" : "text-danger"}>
                {alertingTitle(category.alerting)}
              </span>
            </td>
            {canEdit ?
              <td className="text-nowrap">
                {category.alerting.enabled
                  ? <React.Fragment>
                      {action("Disable Alerting", () => onSetAlerting(category, false))}
                      {action("Edit Scope", () => onEditScope(category))}
                    </React.Fragment>
                  : action("Enable Alerting", () => onSetAlerting(category, true))}
              </td> : null}
          </tr>
        )
      })}
      </tbody>
    </table>
  )

}
