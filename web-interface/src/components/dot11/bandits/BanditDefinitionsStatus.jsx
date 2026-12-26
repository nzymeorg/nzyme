import React from "react";
import moment from "moment";
import numeral from "numeral";
import LoadingSpinner from "../../misc/LoadingSpinner";
import {Link} from "react-router-dom";
import {connectLevelToName} from "../../../util/ConnectLevels";
import ApiRoutes from "../../../util/ApiRoutes";

export default function BanditDefinitionsStatus({status}) {

  if (!status) {
    return <LoadingSpinner />
  }

  if (!status.connect_detection_enabled) {
    return (
        <div className="alert alert-info mb-0">
          Bandits from Nzyme Connect are not detected. The detection is switched off in
          the <Link to={ApiRoutes.DOT11.BANDITS.SETTINGS}>settings</Link>. Custom bandits work without it.
        </div>
    )
  }

  if (!status.loaded) {
    return (
        <div className="alert alert-info mb-0">
          {status.connect_enabled ?
              "No bandit definitions were loaded from Nzyme Connect. The data type may be disabled in Connect. "
              + "Nzyme asks Connect for definitions once per hour. Custom bandits work without them."
              : <React.Fragment>
                No bandit definitions are available from Nzyme Connect. They are provided
                by <a href="https://connect.nzyme.org/" target="_blank" rel="noreferrer">Nzyme Connect</a>, which is
                not set up for this Nzyme cluster. Custom bandits work without it.
              </React.Fragment>}
        </div>
    )
  }

  const unusable = status.unusable_definitions > 0 || status.unusable_rules > 0;

  return (
      <div className="row">
        <div className="col-md-6">
          <dl className="mb-0">
            <dt>Version</dt>
            <dd><span className="machine-data">{status.version}</span></dd>
            {status.level ?
                <React.Fragment>
                  <dt>Level</dt>
                  <dd>{connectLevelToName(status.level)}</dd>
                </React.Fragment> : null}
            <dt>Loaded by This Node</dt>
            <dd className="mb-0">
              {status.loaded_at ?
                  <span title={moment(status.loaded_at).format()}>{moment(status.loaded_at).fromNow()}</span>
                  : <span className="text-muted">Unknown</span>}
            </dd>
          </dl>
        </div>

        <div className="col-md-6">
          <dl className="mb-0">
            <dt>Definitions From Nzyme Connect</dt>
            <dd>{numeral(status.connect_definitions).format("0,0")}</dd>
            <dt>Custom Bandits</dt>
            <dd className={unusable ? undefined : "mb-0"}>{numeral(status.custom_definitions).format("0,0")}</dd>
            {unusable ?
                <React.Fragment>
                  <dt>Definitions This Node Cannot Use</dt>
                  <dd>{numeral(status.unusable_definitions).format("0,0")}</dd>
                  <dt>Rules of Other Definitions This Node Cannot Use</dt>
                  <dd className="mb-0">{numeral(status.unusable_rules).format("0,0")}</dd>
                </React.Fragment> : null}
          </dl>
        </div>
      </div>
  )

}
