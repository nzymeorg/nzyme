import React, {useState} from "react";
import MonitoredFingerprintsTable from "./MonitoredFingerprintsTable";
import Dot11Service from "../../../services/Dot11Service";
import {toast} from "react-toastify";
import RefreshGears from "../../misc/RefreshGears";
import HelpBubble from "../../misc/HelpBubble";
import {resolutionTitle} from "../fingerprints/FingerprintResolutions";

const dot11Service = new Dot11Service();

function MonitoredBSSIDFingerprintsModal(props) {
  const bssid = props.bssid;
  const bumpRevision = props.bumpRevision;
  const parentIsLoading = props.parentIsLoading;

  const [newFingerprint, setNewFingerprint] = useState("");
  const [inBeacons, setInBeacons] = useState(true);
  const [inProbeResponses, setInProbeResponses] = useState(true);
  const [formSubmitting, setFormSubmitting] = useState(false);

  const id = bssid.mac.address.replaceAll(":", "");

  // A fingerprint that is expected already can be added again for the frames it is not expected in yet.
  const formReady = function() {
    const fingerprint = newFingerprint.trim().toLowerCase();
    const existing = bssid.fingerprints.find((fp) => fp.fingerprint === fingerprint);
    const covered = existing && (!inBeacons || existing.in_beacons) && (!inProbeResponses || existing.in_probe_responses);

    return /^[0-9a-f]{64}$/.test(fingerprint) && (inBeacons || inProbeResponses) && !covered;
  }

  const addFingerprint = function (fingerprint) {
    setFormSubmitting(true);

    dot11Service.createMonitoredBSSIDFingerprint(bssid.ssid_uuid, bssid.uuid, fingerprint.trim().toLowerCase(), inBeacons, inProbeResponses, function () {
      bumpRevision();
      toast.success("Fingerprint added.");
      setFormSubmitting(false);
      setNewFingerprint("");
      setInBeacons(true);
      setInProbeResponses(true);
    }, function () {
      toast.error("Could not add fingerprint.");
      setFormSubmitting(false);
    })
  }

  const deleteFingerprint = function (fingerprintUUID) {
    if (!confirm("Really delete fingerprint?")) {
      return;
    }

    dot11Service.deleteMonitoredBSSIDFingerprint(bssid.ssid_uuid, bssid.uuid, fingerprintUUID, function() {
      bumpRevision();
      toast.success("Fingerprint deleted.");
    })
  }

  return (
      <div className="modal configuration-dialog"
           id={"bssid-fingerprints-" + id}
           data-bs-keyboard="true" data-bs-backdrop="static" tabIndex="-1"
           aria-labelledby="staticBackdropLabel" aria-hidden="true">
        <div className="modal-dialog modal-lg">
          <div className="modal-content">
            <div className="modal-header">
              <h3 className="modal-title">
                Expected Fingerprints of BSSID &quot;{bssid.mac.address}&quot; {parentIsLoading ? <RefreshGears /> : null}
              </h3>
              <button type="button" className="btn-close" data-bs-dismiss="modal" aria-label="Close"></button>
            </div>

            <div className="modal-body">
              <p>
                Fingerprints of this BSSID are compared at the {resolutionTitle(bssid.fingerprint_resolution)} resolution.{' '}
                <HelpBubble link="https://go.nzyme.org/wifi-network-monitoring-fingerprints" />
              </p>

              <MonitoredFingerprintsTable fingerprints={bssid.fingerprints} onDelete={deleteFingerprint} />

              <div className="mb-2">
                <span className="me-3">Expected In</span>
                <div className="form-check form-check-inline">
                  <input className="form-check-input" type="checkbox" id={"fingerprint-beacons-" + id}
                         checked={inBeacons} onChange={(e) => setInBeacons(e.target.checked)} />
                  <label className="form-check-label" htmlFor={"fingerprint-beacons-" + id}>
                    Beacons
                  </label>
                </div>
                <div className="form-check form-check-inline">
                  <input className="form-check-input" type="checkbox" id={"fingerprint-proberesp-" + id}
                         checked={inProbeResponses} onChange={(e) => setInProbeResponses(e.target.checked)} />
                  <label className="form-check-label" htmlFor={"fingerprint-proberesp-" + id}>
                    Probe Responses
                  </label>
                </div>
              </div>

              <div className="input-group mb-3">
                <input type="text"
                       className="form-control"
                       placeholder="e54f990fd67dcb754163ee9f663622d769caee9f864662101a8682506199573a"
                       value={newFingerprint}
                       onChange={(e) => setNewFingerprint(e.target.value)} />
                <button className="btn btn-secondary"
                        disabled={!formReady()}
                        onClick={() => { addFingerprint(newFingerprint) }}>
                  {formSubmitting ? "Please wait..." : "Add Fingerprint"}
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>
  )
}

export default MonitoredBSSIDFingerprintsModal;