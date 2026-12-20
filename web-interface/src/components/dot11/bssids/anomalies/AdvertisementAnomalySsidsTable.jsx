import React, {useContext, useState} from "react";
import {Link} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import {UserContext} from "../../../../App";
import {userHasPermission} from "../../../../util/Tools";
import ApiRoutes from "../../../../util/ApiRoutes";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../../misc/Paginator";
import PivotLink from "../../../shared/PivotLink";
import AutomaticDot11MacAddressLink from "../../../shared/context/macs/AutomaticDot11MacAddressLink";
import ApprovalStatus from "../../monitoring/ssid/ApprovalStatus";
import AccessPointFingerprint from "../../fingerprints/AccessPointFingerprint";
import {bssidsAdvertisingSsidLink, clientsAskingForSsidLink} from "./AdvertisementAnomalyLinks";

const seenIn = (ssid) => {
  if (ssid.beacon_frames > 0 && ssid.proberesp_frames > 0) {
    return "Beacons and Probe Responses";
  }

  return ssid.proberesp_frames > 0 ? "Probe Responses" : "Beacons";
}

const signalStrength = (ssid) => {
  if (ssid.signal_strength_min === null || ssid.signal_strength_min === undefined
      || ssid.signal_strength_max === null || ssid.signal_strength_max === undefined) {
    return <span className="text-muted">Unknown</span>
  }

  if (ssid.signal_strength_min === ssid.signal_strength_max) {
    return ssid.signal_strength_min + " dBm";
  }

  return ssid.signal_strength_min + " to " + ssid.signal_strength_max + " dBm";
}

export default function AdvertisementAnomalySsidsTable({ssids, page, setPage, perPage, timeRange, swarm = false,
                                                       failed = false}) {

  const user = useContext(UserContext);

  const [expanded, setExpanded] = useState([]);

  const toggle = (ssid) => (e) => {
    e.preventDefault();
    setExpanded((current) => current.includes(ssid) ? current.filter((s) => s !== ssid) : [...current, ssid]);
  }

  const requestedBy = (ssid) => {
    if (ssid.requested_by === null || ssid.requested_by === undefined) {
      return (
          <span className="text-muted">
            Not evaluated{ssid.appeared_with_anomaly === false ? " (advertised before this anomaly)" : ""}
          </span>
      )
    }

    if (ssid.requested_by_count === 0) {
      return <span className="text-muted">No clients</span>
    }

    return (
        <a href="#" onClick={toggle(ssid.ssid)} aria-expanded={expanded.includes(ssid.ssid)}>
          {numeral(ssid.requested_by_count).format("0,0")} {ssid.requested_by_count === 1 ? "client" : "clients"}
        </a>
    )
  }

  const bssids = (ssid) => {
    if (!ssid.bssids || ssid.bssids.length === 0) {
      return <span className="text-muted">Unknown</span>
    }

    const first = ssid.bssids[0];

    return (
        <React.Fragment>
          <AutomaticDot11MacAddressLink mac={first.mac.address} type={first.type} addressWithContext={first.mac} />
          {ssid.bssid_count > 1 ?
              <div>
                <a href="#" className="text-nowrap" onClick={toggle(ssid.ssid)}
                   aria-expanded={expanded.includes(ssid.ssid)}>
                  +{numeral(ssid.bssid_count - 1).format("0,0")} more
                </a>
              </div> : null}
        </React.Fragment>
    )
  }

  const hasRequesters = (ssid) => ssid.requested_by && ssid.requested_by.length > 0;
  const hasMoreBssids = (ssid) => swarm && ssid.bssids && ssid.bssids.length > 1;

  const monitoring = (ssid) => {
    if (ssid.is_monitored) {
      if (ssid.monitored_network_uuid && userHasPermission(user, "dot11_monitoring_manage")) {
        return <Link to={ApiRoutes.DOT11.MONITORING.SSID_DETAILS(ssid.monitored_network_uuid)}>Monitored Network</Link>
      }

      return "Monitored Network";
    }

    if (ssid.is_approved === null || ssid.is_approved === undefined) {
      return <span className="text-muted">Unknown</span>
    }

    return <ApprovalStatus approved={ssid.is_approved} />
  }

  if (failed) {
    return <div className="alert alert-warning mb-0">The SSIDs could not be loaded.</div>
  }

  if (!ssids) {
    return <GenericWidgetLoadingSpinner height={150} />
  }

  if (ssids.total === 0) {
    return <div className="alert alert-info mb-0">No SSIDs recorded.</div>
  }

  return (
      <React.Fragment>
        <table className="table table-sm table-hover table-striped mb-4 mt-3">
          <thead>
          <tr>
            <th>SSID</th>
            {swarm ? <th>BSSID</th> : null}
            {swarm ? <th>Signal Strength</th> : null}
            {swarm ? <th>Fingerprint</th> : null}
            <th>Seen In</th>
            <th>Frames</th>
            <th>{swarm ? "First Seen" : "First Advertised by This BSSID"}</th>
            <th>Clients That Asked for It First</th>
            <th>SSID Monitoring</th>
          </tr>
          </thead>
          <tbody>
          {ssids.ssids.map((ssid) => {
            return (
                <React.Fragment key={ssid.ssid}>
                  <tr>
                    <td className="text-break" style={{maxWidth: 360}}>
                      <bdi>{ssid.ssid}</bdi>
                      <PivotLink to={bssidsAdvertisingSsidLink(ssid.ssid, timeRange)}
                                 title="BSSIDs that advertise this SSID"
                                 icon={true}
                                 className="ms-2 small" />
                    </td>
                    {swarm ? <td>{bssids(ssid)}</td> : null}
                    {swarm ? <td>{signalStrength(ssid)}</td> : null}
                    {swarm ?
                        <td>
                          {ssid.fingerprint
                              ? <AccessPointFingerprint fingerprint={ssid.fingerprint}
                                                        timeRange={timeRange ? timeRange : undefined}
                                                        shortened={true} />
                              : <span className="text-muted">Unknown</span>}
                        </td>
                        : null}
                    <td>{seenIn(ssid)}</td>
                    <td title={numeral(ssid.beacon_frames).format("0,0") + " beacons, "
                        + numeral(ssid.proberesp_frames).format("0,0") + " probe responses"}>
                      {numeral(ssid.beacon_frames + ssid.proberesp_frames).format("0,0")}
                    </td>
                    <td>{moment(ssid.first_advertised).format()}</td>
                    <td>{requestedBy(ssid)}</td>
                    <td>{monitoring(ssid)}</td>
                  </tr>
                  {(hasRequesters(ssid) || hasMoreBssids(ssid)) && expanded.includes(ssid.ssid) ?
                      <tr className="table-detail-row">
                        <td colSpan={swarm ? 9 : 6} className="anomaly-detail-cell">
                          <div className="anomaly-detail">
                            {hasMoreBssids(ssid) ?
                                <div className="anomaly-detail-section">
                                  <div>
                                    <div className="anomaly-detail-label">BSSIDs That Advertised This SSID</div>
                                    <div className="text-muted">
                                      {numeral(ssid.bssid_count).format("0,0")} BSSIDs
                                    </div>
                                  </div>

                                  <div>
                                    <div className="anomaly-address-list">
                                      {ssid.bssids.map((bssid) => {
                                        return (
                                            <div key={bssid.mac.address}>
                                              <AutomaticDot11MacAddressLink mac={bssid.mac.address}
                                                                            type={bssid.type}
                                                                            addressWithContext={bssid.mac} />
                                            </div>
                                        )
                                      })}
                                    </div>

                                    {ssid.bssid_count > ssid.bssids.length ?
                                        <div className="text-muted mt-1">
                                          +{numeral(ssid.bssid_count - ssid.bssids.length).format("0,0")} more
                                        </div> : null}
                                  </div>
                                </div> : null}

                            {hasRequesters(ssid) ?
                                <div className="anomaly-detail-section">
                                  <div>
                                    <div className="anomaly-detail-label">Clients That Asked for This SSID First</div>
                                    <div className="text-muted">
                                      {numeral(ssid.requested_by_count).format("0,0")}{" "}
                                      {ssid.requested_by_count === 1 ? "client" : "clients"}
                                    </div>
                                  </div>

                                  <div>
                                    <div className="anomaly-address-list">
                                      {ssid.requested_by.map((client) => {
                                        return (
                                            <div key={client.mac.address}>
                                              <AutomaticDot11MacAddressLink mac={client.mac.address}
                                                                            type={client.type}
                                                                            addressWithContext={client.mac} />
                                            </div>
                                        )
                                      })}
                                    </div>

                                    {ssid.requested_by_count > ssid.requested_by.length ?
                                        <div className="text-muted mt-1">
                                          +{numeral(ssid.requested_by_count - ssid.requested_by.length).format("0,0")} more
                                        </div> : null}

                                    <div className="mt-2">
                                      <PivotLink to={clientsAskingForSsidLink(ssid.ssid, timeRange)}>
                                        All Clients That Asked for This SSID
                                      </PivotLink>
                                    </div>
                                  </div>
                                </div> : null}
                          </div>
                        </td>
                      </tr> : null}
                </React.Fragment>
            )
          })}
          </tbody>
        </table>

        <Paginator itemCount={ssids.total} perPage={perPage} setPage={setPage} page={page} />
      </React.Fragment>
  )

}
