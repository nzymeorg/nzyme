import React, {useState} from "react";
import numeral from "numeral";
import MonitoredBSSIDFingerprintsModal from "./MonitoredBSSIDFingerprintsModal";
import Dot11Service from "../../../services/Dot11Service";
import {toast} from "react-toastify";
import Dot11MacAddress from "../../shared/context/macs/Dot11MacAddress";
import {Link} from "react-router-dom";
import ApiRoutes from "../../../util/ApiRoutes";
import {floorTitle} from "../../locations/building/BuildingModel";
import LocationLink from "../../shared/locations/LocationLink";
import HelpBubble from "../../misc/HelpBubble";
import useRowSelection from "../../ethernet/assets/identity/useRowSelection";
import FindingsBulkActions from "../../ethernet/assets/identity/FindingsBulkActions";
import {FINGERPRINT_RESOLUTIONS, resolutionTitle} from "../fingerprints/FingerprintResolutions";

const dot11Service = new Dot11Service();

function MonitoredBSSIDs(props) {

  const ssidUuid = props.ssidUuid;
  const bssids = props.bssids;
  const bssidAlertingEnabled = props.bssidAlertingEnabled;
  const fingerprintAlertingEnabled = props.fingerprintAlertingEnabled;

  const bumpRevision = props.bumpRevision;
  const parentIsLoading = props.parentIsLoading;

  const selection = useRowSelection(bssids ? bssids : []);
  const [settingResolution, setSettingResolution] = useState(false);

  if (!bssids || bssids.length === 0) {
    return (
        <div className="alert alert-info">
          No monitored BSSIDs configured yet. Import the access points that taps recorded or add BSSIDs by hand.
        </div>
    )
  }

  const counted = (count) => numeral(count).format("0,0") + (count === 1 ? " BSSID" : " BSSIDs");
  const selectedUuids = new Set(selection.selected);

  const resolutionActions = FINGERPRINT_RESOLUTIONS.map((resolution) => {
    return {
      label: "Set " + resolution.title + " fingerprint resolution for",
      onSelected: (e) => {
        e.preventDefault();

        const selected = selection.selected;
        if (settingResolution || !confirm("Really set the fingerprint resolution of " + counted(selected.length)
            + " to " + resolution.title + "?")) {
          return;
        }

        setSettingResolution(true);
        dot11Service.setMonitoredBSSIDFingerprintResolution(ssidUuid, selected, resolution.id, () => {
          toast.success("Fingerprint resolution of " + counted(selected.length) + " set to " + resolution.title + ".");
          setSettingResolution(false);
          selection.clear();
          bumpRevision();
        }, () => {
          toast.error("Could not set fingerprint resolution.");
          setSettingResolution(false);
        });
      }
    }
  });

  const deleteBSSID = function (e, bssid) {
    e.preventDefault();

    if (!confirm("Really delete BSSID monitoring configuration?")) {
      return;
    }

    dot11Service.deleteMonitoredBSSID(ssidUuid, bssid.uuid, function () {
      bumpRevision();
      toast.success("BSSID monitoring configuration deleted.");
    })
  }

  return (
      <React.Fragment>
        {bssidAlertingEnabled ? null : <div className="alert alert-warning">Alerting for unexpected BSSIDs is disabled.</div>}
        {fingerprintAlertingEnabled ? null : <div className="alert alert-warning">Alerting for unexpected fingerprints is disabled.</div>}

        <div className="d-flex align-items-center mb-2">
          <FindingsBulkActions selectedCount={selection.selected.length}
                               actions={resolutionActions}
                               noun="BSSID" />

          <span className="text-muted ms-2">
            {selection.selected.length > 0 ? counted(selection.selected.length) + " selected of " : null}
            {numeral(bssids.length).format("0,0")} total
          </span>
        </div>

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th>
              <input className="form-check-input" type="checkbox" title="Select all BSSIDs"
                     checked={selection.allSelected} onChange={selection.toggleAll} />
            </th>
            <th>BSSID</th>
            <th>BSSID Vendor</th>
            <th>Access Point</th>
            <th>Expected Fingerprints</th>
            <th className="text-nowrap">
              Fingerprint Resolution{' '}
              <HelpBubble link="https://go.nzyme.org/wifi-network-monitoring-fingerprint-resolution" />
            </th>
            <th>Online in last 15 Minutes</th>
            <th>Fingerprints</th>
            <th>&nbsp;</th>
          </tr>
          </thead>
          <tbody>
          {bssids.map(function(bssid, i) {
            return (
              <tr key={bssid.uuid}>
                <td>
                  <input className="form-check-input" type="checkbox"
                         checked={selectedUuids.has(bssid.uuid)}
                         onChange={() => selection.toggle(bssid.uuid)} />
                </td>
                <td>
                  <Dot11MacAddress addressWithContext={bssid.mac}
                                   href={ApiRoutes.DOT11.NETWORKS.BSSIDS.DETAILS(bssid.mac.address)} />
                </td>
                <td>{bssid.mac.oui ? bssid.mac.oui : "Unknown Vendor"}</td>
                <td>
                  {bssid.access_point ?
                      <>
                        <Link to={ApiRoutes.LOCATIONS.FLOOR(bssid.access_point.location_id, bssid.access_point.floor_id)}>
                          {bssid.access_point.name}
                        </Link>{' '}
                        <span className="text-muted">
                          ({floorTitle({number: bssid.access_point.floor_number})},{' '}
                          <LocationLink id={bssid.access_point.location_id} name={bssid.access_point.location_name} />)
                        </span>
                      </>
                      : <span className="text-muted">None</span>}
                </td>
                <td>{bssid.fingerprints.length}</td>
                <td>{resolutionTitle(bssid.fingerprint_resolution)}</td>
                <td>
                  {bssid.is_online ? <i className="fa-solid fa-circle-check text-success"></i>
                      : <i className="fa-solid fa-triangle-exclamation text-danger"></i>}
                </td>
                <td>
                  <a href="#"
                     data-bs-toggle="modal"
                     data-bs-target={"#bssid-fingerprints-" + bssid.mac.address.replaceAll(":", "")}>
                    Manage Expected Fingerprints
                  </a>
                </td>
                <td>
                  <a href="#" onClick={(e) => deleteBSSID(e, bssid)}>Delete</a>
                </td>
              </tr>
            )
          })}
          </tbody>
        </table>

        {bssids.map(function(bssid, i) {
          return <MonitoredBSSIDFingerprintsModal key={bssid.uuid}
                                                  bssid={bssid}
                                                  bumpRevision={bumpRevision}
                                                  parentIsLoading={parentIsLoading} />
        })}
      </React.Fragment>
  )

}

export default MonitoredBSSIDs;