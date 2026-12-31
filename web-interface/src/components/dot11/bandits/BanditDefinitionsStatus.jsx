import React from "react";
import LoadingSpinner from "../../misc/LoadingSpinner";
import {Link} from "react-router-dom";
import LoadedDefinitions from "../bssids/devices/LoadedDefinitions";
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

  return <LoadedDefinitions status={status}
                            counts={[
                              {title: "Definitions From Nzyme Connect", value: status.connect_definitions},
                              {title: "Custom Bandits", value: status.custom_definitions}
                            ]} />

}
