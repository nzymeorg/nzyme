import React from "react";
import {sourceFrames} from "../fingerprints/FingerprintResolutions";
import AccessPointFingerprint from "../fingerprints/AccessPointFingerprint";

function MonitoredFingerprintsTable(props) {
  const fingerprints = props.fingerprints;
  const onDelete = props.onDelete;

  if (!fingerprints || fingerprints.length === 0) {
    return (
        <div className="alert alert-info">
          No fingerprints are configured for this BSSID yet.
        </div>
    )
  }

  return (
      <table className="table table-sm table-hover table-striped">
        <thead>
        <tr>
          <th>Fingerprint</th>
          <th>Expected In</th>
          <th>Resolutions</th>
          <th>&nbsp;</th>
        </tr>
        </thead>
        <tbody>
        {fingerprints.map(function(fingerprint) {
          return (
              <tr key={fingerprint.uuid}>
                <td><AccessPointFingerprint fingerprint={fingerprint.fingerprint} newTabOnly={true} /></td>
                <td>{sourceFrames(fingerprint.in_beacons, fingerprint.in_probe_responses)}</td>
                <td>
                  {fingerprint.parameters_known ? "High, Medium, Low"
                      : <span title="The parameters of this fingerprint are not known.">High</span>}
                </td>
                <td><a href="#" onClick={(e) => { e.preventDefault(); onDelete(fingerprint.uuid); }}>Delete</a></td>
              </tr>
          )
        })}
        </tbody>
      </table>
  )

}

export default MonitoredFingerprintsTable;
