import React from "react";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import LoadedDefinitions from "./LoadedDefinitions";

export default function DeviceDefinitionsStatus({status}) {

  if (!status) {
    return <LoadingSpinner />
  }

  if (!status.loaded) {
    return (
        <div className="alert alert-info mb-0">
          {status.connect_enabled ?
              "No WiFi device definitions were loaded from Nzyme Connect. The data type may be disabled in Connect. "
              + "Nzyme asks Connect for definitions once per hour."
              : <React.Fragment>
                No WiFi device definitions are available. They are provided
                by <a href="https://connect.nzyme.org/" target="_blank" rel="noreferrer">Nzyme Connect</a>, which is
                not set up for this Nzyme cluster.
              </React.Fragment>}
        </div>
    )
  }

  return <LoadedDefinitions status={status}
                            counts={[
                              {title: "Definitions", value: status.definition_count},
                              {title: "Categories", value: status.category_count},
                              {title: "Bandits", value: status.bandit_count}
                            ]} />

}
