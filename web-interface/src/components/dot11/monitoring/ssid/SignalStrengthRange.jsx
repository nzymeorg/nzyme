import React from "react";
import {signalStrengthClassName} from "../../../shared/SignalStrength";

export default function SignalStrengthRange({low, high, tapName, measuredAt}) {

  if (low === null || low === undefined || high === null || high === undefined) {
    return (
        <span title={measuredAt ? "No signal strength is available." : "Not measured yet."} style={{cursor: "help"}}>
          <i className="fa-solid fa-signal text-muted"></i> N/A
        </span>
    )
  }

  return (
      <span title={tapName ? "Measured at tap \"" + tapName + "\"." : null} style={tapName ? {cursor: "help"} : null}>
        <i className={"fa-solid fa-signal " + signalStrengthClassName(high)}></i>{' '}
        {low === high ? high + " dBm" : low + " dBm to " + high + " dBm"}
      </span>
  )

}
