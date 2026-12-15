import React from "react";
import moment from "moment";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import {formatCount} from "../details/AssetProfileHelpers";

const LEVELS = {free: "Free", protect: "Protect", mission: "Mission"};

export default function DeviceDefinitionsStatus({status}) {

  if (!status) {
    return <LoadingSpinner />
  }

  const time = (timestamp) => {
    if (!timestamp) {
      return <span className="text-muted">Unknown</span>
    }

    return <span title={moment(timestamp).format()}>{moment(timestamp).fromNow()}</span>
  }

  return (
    <React.Fragment>
      <p className="text-muted">
        Nzyme compares what it recorded of an asset with the device definitions to tell what the asset likely is.
      </p>

      <div className="row">
        <div className="col-md-6">
          <dl className="mb-0">
            <dt>Version</dt>
            <dd><span className="machine-data">{status.version}</span></dd>
            {status.level ?
              <React.Fragment>
                <dt>Level</dt>
                <dd>{LEVELS[status.level] ? LEVELS[status.level] : status.level}</dd>
              </React.Fragment> : null}
            <dt>Loaded by This Node</dt>
            <dd>{time(status.loaded_at)}</dd>
            <dt>Last Run on This Node</dt>
            <dd>{status.last_run_at ? time(status.last_run_at) : <span className="text-muted">None since this node started</span>}</dd>
            <dt>Last Evaluation of an Asset</dt>
            <dd>{status.last_evaluated_at ? time(status.last_evaluated_at) : <span className="text-muted">None yet</span>}</dd>
            <dt>Assets Waiting for Evaluation</dt>
            <dd className="mb-0">{formatCount(status.due_assets)}</dd>
          </dl>
        </div>

        <div className="col-md-6">
          <dl className="mb-0">
            <dt>Definitions</dt>
            <dd>{formatCount(status.definitions)}</dd>
            <dt>Categories</dt>
            <dd>{formatCount(status.categories)}</dd>
            <dt>Vampires</dt>
            <dd className={status.unusable_definitions > 0 ? undefined : "mb-0"}>{formatCount(status.vampires)}</dd>
            {status.unusable_definitions > 0 ?
              <React.Fragment>
                <dt>Definitions This Node Cannot Use</dt>
                <dd className="mb-0">{formatCount(status.unusable_definitions)}</dd>
              </React.Fragment> : null}
          </dl>
        </div>
      </div>
    </React.Fragment>
  )

}
