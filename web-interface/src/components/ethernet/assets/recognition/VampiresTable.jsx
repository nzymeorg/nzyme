import React from "react";
import {Link} from "react-router-dom";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import Paginator from "../../../misc/Paginator";
import ApiRoutes from "../../../../util/ApiRoutes";
import {alertingTitle} from "./DeviceDefinitionHelpers";
import RecognizedAssetsLink from "./RecognizedAssetsLink";

const action = (title, onClick) => (
  <a href="#" className="me-3" onClick={(e) => { e.preventDefault(); onClick(); }}>{title}</a>
);

export default function VampiresTable({vampires, page, setPage, perPage, canEdit, onSetAlerting, onEditScope}) {

  if (!vampires) {
    return <LoadingSpinner />
  }

  if (vampires.definitions.length === 0) {
    return <div className="alert alert-info mb-0">The device definitions contain no vampires.</div>
  }

  return (
    <React.Fragment>
      <table className="table table-sm table-hover table-striped">
        <thead>
        <tr>
          <th>Name</th>
          <th>Category</th>
          <th>Vendor</th>
          <th>Reason</th>
          <th>Recognized Assets</th>
          <th>Alerting</th>
          {canEdit ? <th>Actions</th> : null}
        </tr>
        </thead>
        <tbody>
        {vampires.definitions.map((vampire) => {
          return (
            <tr key={vampire.id}>
              <td>
                <Link to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.DEFINITION_DETAILS(vampire.id)}>{vampire.name}</Link>
              </td>
              <td>{vampire.category.name}</td>
              <td>{vampire.vendor ? vampire.vendor : <span className="text-muted">None</span>}</td>
              <td>{vampire.vampire_reason ? vampire.vampire_reason : <span className="text-muted">None</span>}</td>
              <td>
                <RecognizedAssetsLink count={vampire.recognized_assets} field="device" value={vampire.name} />
              </td>
              <td>
                <span className={vampire.alerting.enabled ? "text-success" : "text-danger"}>
                  {alertingTitle(vampire.alerting)}
                </span>
                {vampire.alerting.inherited ? <span className="text-muted"> (follows the category)</span> : null}
              </td>
              {canEdit ?
                <td className="text-nowrap">
                  {vampire.alerting.enabled
                    ? <React.Fragment>
                        {action("Disable Alerting", () => onSetAlerting(vampire, false))}
                        {action("Edit Scope", () => onEditScope(vampire))}
                      </React.Fragment>
                    : action("Enable Alerting", () => onSetAlerting(vampire, true))}
                  {vampire.alerting.inherited ? null : action("Follow Category", () => onSetAlerting(vampire, null))}
                </td> : null}
            </tr>
          )
        })}
        </tbody>
      </table>

      <Paginator itemCount={vampires.total} perPage={perPage} setPage={setPage} page={page} />
    </React.Fragment>
  )

}
