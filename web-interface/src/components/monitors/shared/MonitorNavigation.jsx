import React from "react";
import {Link} from "react-router-dom";
import ApiRoutes from "../../../util/ApiRoutes";
import {monitorTypeToSubsystem} from "./MonitorUserPermission";

export const CONNECT_MONITORS_HELP_LINKS = {
  MONITORS: "https://go.nzyme.org/connect-monitors",
  EXCLUSIONS: "https://go.nzyme.org/connect-monitors-exclusions"
}

export const monitorsIndexRoute = (type) => {
  switch (monitorTypeToSubsystem(type)) {
    case "DOT11":
      return ApiRoutes.DOT11.MONITORING.MONITORS.INDEX;
    case "BLUETOOTH":
      return ApiRoutes.BLUETOOTH.MONITORING.MONITORS.INDEX;
    default:
      return ApiRoutes.ETHERNET.MONITORING.MONITORS.INDEX;
  }
}

export function MonitorBreadcrumbs({type, children}) {

  const subsystem = () => {
    switch (monitorTypeToSubsystem(type)) {
      case "DOT11":
        return (
          <React.Fragment>
            <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.OVERVIEW}>WiFi</Link></li>
            <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.MONITORING.INDEX}>Monitoring</Link></li>
          </React.Fragment>
        )
      case "BLUETOOTH":
        return (
          <React.Fragment>
            <li className="breadcrumb-item">Bluetooth</li>
            <li className="breadcrumb-item">Monitoring</li>
          </React.Fragment>
        )
      default:
        return (
          <React.Fragment>
            <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.OVERVIEW}>Ethernet</Link></li>
            <li className="breadcrumb-item">Monitoring</li>
          </React.Fragment>
        )
    }
  }

  return (
    <nav aria-label="breadcrumb">
      <ol className="breadcrumb">
        {subsystem()}
        <li className="breadcrumb-item"><Link to={monitorsIndexRoute(type)}>Monitors</Link></li>
        {children}
      </ol>
    </nav>
  )

}
