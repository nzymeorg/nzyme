import React from "react";

export function MonitorEnabledState({enabled}) {
  return <span className={enabled ? "text-success" : "text-warning"}>{enabled ? "Enabled" : "Disabled"}</span>
}

export function MonitorAlertingState({enabled}) {
  return <span className={enabled ? "text-success" : "text-info"}>{enabled ? "Enabled" : "Disabled"}</span>
}
