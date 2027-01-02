import React from "react";

export const monitorIsProvided = (monitor) => !monitor.connect || monitor.connect.available;

export const connectIsSetUp = (monitor) => !monitor.connect || monitor.connect.connect_enabled !== false;

export default function MonitorStatusIndicator({monitor}) {

  if (!monitor.enabled) {
    return <i className="fa-solid fa-circle text-muted" title="Monitor is disabled."></i>
  }

  if (!monitorIsProvided(monitor)) {
    return <i className="fa-solid fa-circle text-muted"
              title={connectIsSetUp(monitor)
                ? "Monitor is not evaluated because Nzyme Connect no longer provides it."
                : "Monitor is not evaluated because Nzyme Connect is not set up."}></i>
  }

  if (monitor.alerted) {
    return <i className="fa-solid fa-circle text-danger blink"
              title={monitor.alerting_enabled === false
                ? "Monitor is currently triggered. It raises no alert because alerting is disabled."
                : "Monitor is currently alerted."}></i>
  }

  if (monitor.evaluation_timed_out) {
    return <i className="fa-solid fa-circle text-warning"
              title="The last run did not finish in time and counted nothing."></i>
  }

  return <i className="fa-solid fa-circle text-success" title="Monitor is not currently alerted."></i>

}
