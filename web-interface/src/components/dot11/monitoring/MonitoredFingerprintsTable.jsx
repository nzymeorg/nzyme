import React from "react";
import {sourceFrames} from "../fingerprints/FingerprintResolutions";
import AccessPointFingerprint from "../fingerprints/AccessPointFingerprint";
import HelpBubble from "../../misc/HelpBubble";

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
          <th>&nbsp;</th>
        </tr>
        </thead>
        <tbody>
        {fingerprints.map(function(fingerprint) {
          return (
              <tr key={fingerprint.uuid}>
                <td>
                  <AccessPointFingerprint fingerprint={fingerprint.fingerprint} newTabOnly={true} />
                  {fingerprint.parameters_known ? null :
                      <div className="text-muted small">
                        The parameters of this fingerprint are not known.{' '}
                        <HelpBubble link="https://go.nzyme.org/wifi-network-monitoring-fingerprints" />
                      </div>}
                </td>
                <td>{sourceFrames(fingerprint.in_beacons, fingerprint.in_probe_responses)}</td>
                <td><a href="#" onClick={(e) => { e.preventDefault(); onDelete(fingerprint.uuid); }}>Delete</a></td>
              </tr>
          )
        })}
        </tbody>
      </table>
  )

}

export default MonitoredFingerprintsTable;
