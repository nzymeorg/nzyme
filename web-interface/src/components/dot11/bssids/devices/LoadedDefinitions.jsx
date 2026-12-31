import React from "react";
import moment from "moment";
import numeral from "numeral";
import {connectLevelToName} from "../../../../util/ConnectLevels";

export default function LoadedDefinitions({status, counts}) {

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
            {counts.map((count, i) => {
              return (
                  <React.Fragment key={count.title}>
                    <dt>{count.title}</dt>
                    <dd className={unusable || i < counts.length - 1 ? undefined : "mb-0"}>
                      {numeral(count.value).format("0,0")}
                    </dd>
                  </React.Fragment>
              )
            })}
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
