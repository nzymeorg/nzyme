import React, {useContext, useEffect, useRef, useState} from "react";
import moment from "moment";
import {toast} from "react-toastify";
import Dot11Service from "../../../services/Dot11Service";
import {TapContext} from "../../../App";
import LoadingSpinner from "../../misc/LoadingSpinner";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import {copyToClipboard} from "../../../util/Clipboard";
import AccessPointFingerprint from "./AccessPointFingerprint";
import FingerprintComparison from "./FingerprintComparison";
import FingerprintDetails from "./FingerprintDetails";
import {parameterTitles, resolutionTitle, sourceFrames} from "./FingerprintResolutions";

const dot11Service = new Dot11Service();

const PARAMETERS = "parameters";
const COMPARISON = "comparison";

export default function BSSIDFingerprints({bssid, ssid = null, timeRange, setTimeRange}) {

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;
  const tapsKey = Array.isArray(selectedTaps) ? selectedTaps.join(",") : selectedTaps;

  const [fingerprints, setFingerprints] = useState(null);
  const [failed, setFailed] = useState(false);
  const [selected, setSelected] = useState(null);
  const [shareable, setShareable] = useState(null);
  const [copied, setCopied] = useState(false);

  const detailsCard = useRef(null);

  useEffect(() => {
    const controller = new AbortController();

    setFingerprints(null);
    setFailed(false);
    setSelected(null);
    if (ssid === null) {
      dot11Service.findFingerprintsOfBSSID(bssid, timeRange, selectedTaps, setFingerprints, () => setFailed(true),
          controller.signal);
    } else {
      dot11Service.findFingerprintsOfSSID(bssid, ssid, timeRange, selectedTaps, setFingerprints,
          () => setFailed(true), controller.signal);
    }

    return () => controller.abort();
  }, [bssid, ssid, timeRange, tapsKey]);

  // The card opens below a list of up to 50 fingerprints.
  useEffect(() => {
    setShareable(null);
    setCopied(false);

    if (selected && detailsCard.current) {
      detailsCard.current.scrollIntoView({behavior: "smooth", block: "nearest"});
    }
  }, [selected]);

  const toggle = (e, selection) => {
    e.preventDefault();
    setSelected((previous) => previous && previous.fingerprint === selection.fingerprint
        && previous.view === selection.view ? null : selection);
  }

  const close = (e) => {
    e.preventDefault();
    setSelected(null);
  }

  const copy = (e) => {
    e.preventDefault();
    copyToClipboard(shareable)
        .then(() => setCopied(true))
        .catch(() => toast.error("Could not copy to the clipboard."));
  }

  const list = () => {
    if (failed) {
      return <div className="alert alert-warning mb-0">Could not look up fingerprints. Try a shorter time range.</div>
    }

    if (!fingerprints) {
      return <LoadingSpinner />
    }

    if (fingerprints.fingerprints.length === 0) {
      return <div className="alert alert-info mb-0">No fingerprints recorded.</div>
    }

    const mostCommon = fingerprints.fingerprints[0];

    const differences = (fingerprint) => {
      if (fingerprint.fingerprint === mostCommon.fingerprint) {
        return <span className="text-muted">Is most common</span>
      }

      if (!fingerprint.differences) {
        return <span className="text-muted">Parameters not known</span>
      }

      return (
          <a href="#" onClick={(e) => toggle(e, {view: COMPARISON, fingerprint: fingerprint.fingerprint})}>
            {parameterTitles(fingerprint.differences)}
          </a>
      )
    }

    const matchingResolutions = (fingerprint) => {
      if (fingerprint.fingerprint === mostCommon.fingerprint || !fingerprint.matching_resolutions) {
        return <span className="text-muted">n/a</span>
      }

      if (fingerprint.matching_resolutions.length === 0) {
        return "No resolution";
      }

      return fingerprint.matching_resolutions.map(resolutionTitle).join(", ");
    }

    return (
        <React.Fragment>
          <table className="table table-sm table-hover table-striped mb-0">
            <thead>
            <tr>
              <th>Fingerprint</th>
              <th>Source Frames</th>
              <th>First Seen</th>
              <th>Last Seen</th>
              <th>Differs From Most Common In</th>
              <th>Matches Most Common At</th>
              <th>&nbsp;</th>
            </tr>
            </thead>
            <tbody>
            {fingerprints.fingerprints.map((fingerprint) => (
                <tr key={fingerprint.fingerprint}
                    className={selected && selected.fingerprint === fingerprint.fingerprint ? "table-active" : null}>
                  <td className="fingerprint-hash">
                    <AccessPointFingerprint fingerprint={fingerprint.fingerprint} timeRange={timeRange} />
                  </td>
                  <td>
                    {sourceFrames(fingerprint.in_beacons, fingerprint.in_probe_responses)
                        || <span className="text-muted">Unknown</span>}
                  </td>
                  <td className="text-nowrap" title={moment(fingerprint.first_seen).format()}>
                    {moment(fingerprint.first_seen).fromNow()}
                  </td>
                  <td className="text-nowrap" title={moment(fingerprint.last_seen).format()}>
                    {moment(fingerprint.last_seen).fromNow()}
                  </td>
                  <td>{differences(fingerprint)}</td>
                  <td>{matchingResolutions(fingerprint)}</td>
                  <td className="text-nowrap">
                    <a href="#" onClick={(e) => toggle(e, {view: PARAMETERS, fingerprint: fingerprint.fingerprint})}>
                      Parameters
                    </a>
                  </td>
                </tr>
            ))}
            </tbody>
          </table>

          {fingerprints.limited ?
              <p className="text-muted mt-2 mb-0">
                The list is limited to the {fingerprints.limit} most reported fingerprints.
              </p> : null}
        </React.Fragment>
    )
  }

  return (
      <React.Fragment>
        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Fingerprints"
                                       urlKey="fingerprints"
                                       timeRange={timeRange}
                                       setTimeRange={setTimeRange}
                                       helpLink="https://go.nzyme.org/wifi-fingerprinting-card" />

                {list()}
              </div>
            </div>
          </div>
        </div>

        {selected && fingerprints && fingerprints.fingerprints.length > 0 ?
            <div className="row mt-3" ref={detailsCard}>
              <div className="col-md-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title={selected.view === COMPARISON
                                               ? "Difference to Most Common Fingerprint" : "Fingerprint Parameters"}
                                           hideTimeRange={true}
                                           helpLink={selected.view === COMPARISON
                                               ? "https://go.nzyme.org/wifi-fingerprinting-difference"
                                               : "https://go.nzyme.org/wifi-fingerprinting-parameters"} />

                    <div className="d-flex justify-content-between align-items-start mb-3">
                      <span><AccessPointFingerprint fingerprint={selected.fingerprint} timeRange={timeRange} /></span>
                      <span className="text-nowrap ms-3">
                        {shareable ?
                            <a href="#" className="me-3" onClick={copy}>{copied ? "Copied" : "Copy for Sharing"}</a>
                            : null}
                        <a href="#" onClick={close}>Close</a>
                      </span>
                    </div>

                    {selected.view === COMPARISON
                        ? <FingerprintComparison left={fingerprints.fingerprints[0].fingerprint}
                                                 right={selected.fingerprint}
                                                 leftTitle="Most Common Fingerprint"
                                                 rightTitle="Selected Fingerprint"
                                                 onShareable={setShareable} />
                        : <FingerprintDetails fingerprint={selected.fingerprint}
                                              timeRange={timeRange}
                                              onShareable={setShareable} />}
                  </div>
                </div>
              </div>
            </div> : null}
      </React.Fragment>
  )

}
