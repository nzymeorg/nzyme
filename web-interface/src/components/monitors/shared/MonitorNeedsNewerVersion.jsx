import React from "react";

export default function MonitorNeedsNewerVersion({enabledBefore}) {

  return (
    <div className="alert alert-warning mb-0">
      {enabledBefore ?
        "Nzyme Connect changed this monitor to something that this version of Nzyme cannot use. The monitor keeps "
        + "running with the name, description and filters it last received. It follows Nzyme Connect again after "
        + "Nzyme was upgraded to a newer version."
        : "This monitor needs a newer version of Nzyme. It can be enabled after Nzyme was upgraded."}
    </div>
  )

}
