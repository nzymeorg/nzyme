import React from "react";

import moment from "moment";

const DISABLED_REASONS = {
  not_enabled: "Nzyme Connect is not enabled.",
  no_api_key: "No API key is set. Please enter an API key.",
  configuration_file: <span>Nzyme Connect is disabled by the <code>connect_skip</code> setting in the node
    configuration file.</span>
}

const FAIL_REASONS = {
  api_key_rejected: "Nzyme Connect rejected the API key. Please ensure your API key is correct.",
  unreachable: "Nzyme Connect could not be reached. Please ensure that all Nzyme nodes can connect to it.",
  unexpected_response: "Nzyme Connect answered with an unexpected response. Please check the logs of your Nzyme nodes.",
  not_reporting: "Status reports to Nzyme Connect are failing. Please check the logs of your Nzyme nodes."
}

const text = (texts, reason, fallback) => Object.hasOwn(texts, reason) ? texts[reason] : fallback;

function StatusBox({type, icon, title, refreshFailed, children}) {
  return (
      <div className={"connect-status connect-status-" + type}>
        <div>
          <div className="connect-status-summary">
            <i className={icon}></i> {title}
          </div>
          <div className="connect-status-meta">
            {children}
            {refreshFailed ? " The status could not be refreshed." : null}
          </div>
        </div>
      </div>
  )
}

export default function ConnectStatus({status, refreshFailed}) {

  const lastReportAt = status.last_successful_report_submission
      ? moment(status.last_successful_report_submission) : null;
  const lastReport = lastReportAt && lastReportAt.isValid() ? lastReportAt.fromNow() : null;

  switch (status.connection_summary) {
    case "disabled":
      return (
          <StatusBox type="disabled" icon="fa-solid fa-link-slash" title="Disabled" refreshFailed={refreshFailed}>
            {text(DISABLED_REASONS, status.reason, "Nzyme Connect is disabled.")}
          </StatusBox>
      )
    case "ok":
      return (
          <StatusBox type="ok" icon="fa-regular fa-square-check" title="Connected" refreshFailed={refreshFailed}>
            {lastReport
                ? "The last report was accepted " + lastReport + "."
                : "Nzyme Connect accepts the status reports of this cluster."}
          </StatusBox>
      )
    case "fail":
      return (
          <StatusBox type="fail" icon="fa-solid fa-triangle-exclamation" title="Error" refreshFailed={refreshFailed}>
            {text(FAIL_REASONS, status.reason, "Nzyme Connect does not accept the status reports of this cluster.")}
            {lastReport ? " The last report was accepted " + lastReport + "." : null}
          </StatusBox>
      )
    case "pending":
      return (
          <StatusBox type="pending" icon="fa-regular fa-hourglass-half" title="Pending" refreshFailed={refreshFailed}>
            {lastReport
                ? "This cluster has not reconnected to Nzyme Connect yet. The next status report is sent within a "
                    + "minute."
                : "This cluster has not connected to Nzyme Connect yet. The first status report is sent within a "
                    + "minute."}
          </StatusBox>
      )
    default:
      return (
          <StatusBox type="disabled" icon="fa-regular fa-circle-question" title="Unknown"
                     refreshFailed={refreshFailed}>
            The connection status is not known.
          </StatusBox>
      )
  }

}
