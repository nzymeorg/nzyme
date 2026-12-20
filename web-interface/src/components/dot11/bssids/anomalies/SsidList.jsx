import React from "react";

// SSIDs are chosen by whoever sends them. Each is isolated, so that one cannot change how its neighbors read.
export default function SsidList({ssids, limit = null}) {

  if (!ssids || ssids.length === 0) {
    return <span className="text-muted">None</span>
  }

  return (
      <React.Fragment>
        {ssids.map((ssid, i) => <React.Fragment key={i}>{i > 0 ? ", " : null}<bdi>{ssid}</bdi></React.Fragment>)}
        {limit && ssids.length >= limit ?
            <span className="text-muted">. Only {limit} are recorded.</span> : null}
      </React.Fragment>
  )

}
