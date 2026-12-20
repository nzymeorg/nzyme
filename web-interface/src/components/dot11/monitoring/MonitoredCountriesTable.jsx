import React from "react";
import {toast} from "react-toastify";
import Dot11Service from "../../../services/Dot11Service";
import {countryCodeToName} from "./CountryCodes";

const dot11Service = new Dot11Service();

function MonitoredCountriesTable(props) {

  const ssid = props.ssid;
  const bumpRevision = props.bumpRevision;
  const alertingEnabled = props.alertingEnabled;

  const onDelete = function (e, uuid) {
    e.preventDefault();

    if (!confirm("Really delete country code monitoring configuration?")) {
      return;
    }

    dot11Service.deleteMonitoredCountry(ssid.uuid, uuid, function () {
      bumpRevision();
      toast.success("Country code monitoring configuration deleted.");
    })
  }

  if (!ssid.countries || ssid.countries.length === 0) {
    return (
        <div className="alert alert-info">
          No monitored country codes configured yet.
        </div>
    )
  }

  return (
      <React.Fragment>
        {alertingEnabled ? null : <div className="alert alert-warning">Alerting for unexpected country codes is disabled.</div>}

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th>Country Code</th>
            <th>&nbsp;</th>
          </tr>
          </thead>
          <tbody>
          {ssid.countries.map(function(country) {
            return (
                <tr key={country.uuid}>
                  <td>{countryCodeToName(country.country_code)}</td>
                  <td><a href="#" onClick={(e) => onDelete(e, country.uuid)}>Delete</a></td>
                </tr>
            )
          })}
          </tbody>
        </table>
      </React.Fragment>
  )

}

export default MonitoredCountriesTable;
