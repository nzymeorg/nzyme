import React, {useState} from "react";
import {toast} from "react-toastify";
import ApiRoutes from "../../../../util/ApiRoutes";
import {copyToClipboard} from "../../../../util/Clipboard";
import Dot11MacAddress from "../../../shared/context/macs/Dot11MacAddress";
import PivotLink from "../../../shared/PivotLink";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import AccessPointFingerprint from "../../../dot11/fingerprints/AccessPointFingerprint";
import FingerprintComparison from "../../../dot11/fingerprints/FingerprintComparison";
import {resolutionTitle, sourceFrames} from "../../../dot11/fingerprints/FingerprintResolutions";

function MonitorFingerprintAlertDetails(props) {

  const alert = props.alert;
  const closest = alert.attributes.closest_expected_fingerprint;
  const frameTypes = parseInt(alert.attributes.frame_types, 10);
  const framesKnown = frameTypes >= 1 && frameTypes <= 3;

  const [shareable, setShareable] = useState(null);
  const [copied, setCopied] = useState(false);

  const copy = (e) => {
    e.preventDefault();
    copyToClipboard(shareable)
        .then(() => setCopied(true))
        .catch(() => toast.error("Could not copy to the clipboard."));
  }

  return (
      <React.Fragment>
        <div className="row mt-3">
          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <h3>Details</h3>
                <dl>
                  <dt>Affected BSSID</dt>
                  <dd>
                    <Dot11MacAddress href={ApiRoutes.DOT11.NETWORKS.BSSIDS.DETAILS(alert.attributes.bssid)}
                                     address={alert.attributes.bssid}/>
                    <PivotLink to={ApiRoutes.DOT11.NETWORKS.BSSIDS.TIMELIME(alert.attributes.bssid)}
                               title="Timeline of this BSSID"
                               className="ms-1 small"
                               icon={true} />
                  </dd>
                  <dt>Observed Fingerprint</dt>
                  <dd><AccessPointFingerprint fingerprint={alert.attributes.fingerprint} /></dd>
                  {framesKnown ?
                      <React.Fragment>
                        <dt>Source Frames</dt>
                        <dd>{sourceFrames((frameTypes & 1) !== 0, (frameTypes & 2) !== 0)}</dd>
                      </React.Fragment> : null}
                  {closest ?
                      <React.Fragment>
                        <dt>Closest Expected Fingerprint</dt>
                        <dd><AccessPointFingerprint fingerprint={closest} /></dd>
                        <dt>Changed Parameters</dt>
                        <dd>{alert.attributes.changed_parameters}</dd>
                      </React.Fragment> : null}
                  {alert.attributes.resolution ?
                      <React.Fragment>
                        <dt>Compared At Resolution</dt>
                        <dd>{resolutionTitle(alert.attributes.resolution)}</dd>
                      </React.Fragment> : null}

                  <p className="mb-0 mt-3">
                    The network is being broadcast with a fingerprint that is not expected of this
                    BSSID{framesKnown ? " in these frames" : ""}.
                    This might suggest a potential attacker is mimicking your network.
                  </p>
                </dl>
              </div>
            </div>
          </div>

          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <h3>Possible false-positives</h3>

                <p>
                  These circumstances can lead to false-positive alerts of this type:
                </p>

                <ul className="mb-0">
                  <li>A legitimate change of the access point configuration took place and the Nzyme configuration has
                    not been updated.</li>
                  <li>The access point changed a parameter on its own, which a lower fingerprint resolution of the
                    BSSID leaves out.</li>
                </ul>
              </div>
            </div>
          </div>
        </div>

        {closest ?
            <div className="row mt-3">
              <div className="col-md-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Difference to Closest Expected Fingerprint"
                                           hideTimeRange={true}
                                           helpLink="https://go.nzyme.org/wifi-fingerprinting-difference" />

                    {shareable ?
                        <p><a href="#" onClick={copy}>{copied ? "Copied" : "Copy for Sharing"}</a></p> : null}

                    <FingerprintComparison alertUuid={alert.id}
                                           leftTitle="Expected Fingerprint"
                                           rightTitle="Observed Fingerprint"
                                           onShareable={setShareable} />
                  </div>
                </div>
              </div>
            </div> : null}
      </React.Fragment>
  )

}

export default MonitorFingerprintAlertDetails;