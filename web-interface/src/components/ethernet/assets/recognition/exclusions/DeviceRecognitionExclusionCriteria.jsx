import React from "react";

const MAX_LISTED_DEVICES = 3;

export function DeviceRecognitionExclusionDevices({exclusion}) {

  const names = [
    ...(exclusion.definitions ? exclusion.definitions : []),
    ...(exclusion.categories ? exclusion.categories : [])
  ].map((d) => d.name ? d.name : d.id);

  if (names.length === 0) {
    return <span className="text-muted">Every device</span>
  }

  return (
    <React.Fragment>
      {names.slice(0, MAX_LISTED_DEVICES).join(", ")}
      {names.length > MAX_LISTED_DEVICES ?
        <span className="text-muted"> and {names.length - MAX_LISTED_DEVICES} more</span> : null}
    </React.Fragment>
  )

}

export default function DeviceRecognitionExclusionCriteria({exclusion}) {

  const criteria = [];

  if (exclusion.mac) {
    criteria.push({label: exclusion.mac_is_prefix ? "Vendor prefix" : "MAC", value: exclusion.mac, machineData: true});
  }
  if (exclusion.address_cidr) {
    criteria.push({label: "Network", value: exclusion.address_cidr, machineData: true});
  }
  if (exclusion.segment) {
    criteria.push(exclusion.segment.name
      ? {label: "Segment", value: exclusion.segment.name, machineData: false}
      : {label: "Deleted segment", value: null, machineData: false});
  }

  if (criteria.length === 0) {
    return <span className="text-muted">No criteria</span>
  }

  return (
    <React.Fragment>
      {criteria.map((c, i) => {
        return (
          <React.Fragment key={c.label}>
            {i > 0 ? <span className="text-muted"> and </span> : null}
            <span className="text-nowrap">
              {c.label}{c.value ? " " : null}{c.machineData ? <span className="machine-data">{c.value}</span> : c.value}
            </span>
          </React.Fragment>
        )
      })}
    </React.Fragment>
  )

}
