import React from "react";

export function signalStrengthClassName(strength) {
  if (strength > -50) {
    return "signal-strength-good";
  } else if (strength <= -50 && strength >= -71) {
    return "signal-strength-ok";
  } else if (strength < -71) {
    return "signal-strength-bad";
  }
}

function SignalStrength(props) {

  const strength = parseFloat(props.strength);
  const selectedTapCount = props.selectedTapCount;
  const filterElement = props.filterElement;

  const strengthClassName = signalStrengthClassName(strength);

  if (props.unavailableReason || selectedTapCount === null || selectedTapCount > 1) {
    return (
        <span title={props.unavailableReason || "Not available when multiple taps are selected."}
              style={{cursor: "help"}}>
          <i className="fa-solid fa-signal text-muted"></i> N/A
        </span>
    )
  }

  return (
      <React.Fragment>
        <i className={"fa-solid fa-signal " + strengthClassName }></i>{' '}
        {Math.round(strength)} dBm
        {filterElement ? filterElement : null}
      </React.Fragment>
  )

}

export default SignalStrength;