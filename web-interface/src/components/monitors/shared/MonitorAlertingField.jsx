import React from "react";

export default function MonitorAlertingField({enabled, setEnabled, connectDefault = null}) {

  return (
    <div className="mb-3">
      <div className="form-check">
        <input className="form-check-input"
               type="checkbox"
               id="monitor-alerting"
               checked={enabled}
               onChange={(e) => setEnabled(e.target.checked)} />
        <label className="form-check-label" htmlFor="monitor-alerting">
          Raise an alert when the monitor triggers
        </label>
      </div>
      <div className="form-text">
        A monitor that raises no alerts is still evaluated and shows in the list of monitors when it triggers.
        {connectDefault === null ? null :
          " The default of Nzyme Connect is to raise " + (connectDefault ? "an alert" : "no alert")
          + ". The monitor follows the default as long as this setting matches it."}
      </div>
    </div>
  )

}
