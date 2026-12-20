import React, {useContext, useEffect, useMemo, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import {toast} from "react-toastify";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import {UserContext} from "../../../../App";
import {userHasPermission} from "../../../../util/Tools";
import usePageTitle from "../../../../util/UsePageTitle";
import ApiRoutes from "../../../../util/ApiRoutes";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import PageActions, {PageAction} from "../../../shared/PageActions";
import AutomaticDot11MacAddressLink from "../../../shared/context/macs/AutomaticDot11MacAddressLink";
import {Absolute} from "../../../shared/timerange/TimeRange";
import Dot11Service from "../../../../services/Dot11Service";
import AdvertisementAnomalySsidsTable from "./AdvertisementAnomalySsidsTable";
import AdvertisementAnomalyClientsTable from "./AdvertisementAnomalyClientsTable";
import AccessPointFingerprint from "../../fingerprints/AccessPointFingerprint";
import TapLink from "../../../shared/taps/TapLink";
import PivotLink from "../../../shared/PivotLink";
import {beaconSwarmsWithFingerprintLink, createExclusionLink} from "./AdvertisementAnomalyLinks";
import {
  ADVERTISEMENT_ANOMALY_TYPES,
  advertisementAnomalyTypeToName,
  countAtLimit,
  countsBssids,
  isBeaconSwarm,
  swarmThreshold
} from "./AdvertisementAnomalyTypes";

const dot11Service = new Dot11Service();

const REQUEST_MINUTES = 60;
const BSSIDS_PER_NETWORK = 8;
const FINGERPRINT_LIMIT = 25;
const SSIDS_PER_CLIENT = 16;

const DETAILS_HELP_LINK = "https://go.nzyme.org/wifi-advertisement-anomalies-details";

export default function AdvertisementAnomalyDetailsPage() {

  const {uuid} = useParams();

  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);

  const [anomaly, setAnomaly] = useState(null);
  const [loadError, setLoadError] = useState(null);

  const [ssids, setSsids] = useState(null);
  const [ssidsFailed, setSsidsFailed] = useState(false);
  const [ssidsPage, setSsidsPage] = useState(1);

  const [clients, setClients] = useState(null);
  const [clientsFailed, setClientsFailed] = useState(false);
  const [clientsPage, setClientsPage] = useState(1);

  const [revision, setRevision] = useState(new Date());
  const [deleted, setDeleted] = useState(false);

  const perPage = 25;

  usePageTitle(anomaly
      ? "Advertisement Anomaly: " + advertisementAnomalyTypeToName(anomaly.anomaly_type, anomaly.anomaly_title)
      : "Advertisement Anomaly");

  useEffect(() => {
    setAnomaly(null);
    setSsidsPage(1);
    setClientsPage(1);
  }, [uuid, organizationId, tenantId]);

  useEffect(() => setSsids(null), [uuid, organizationId, tenantId, ssidsPage]);
  useEffect(() => setClients(null), [uuid, organizationId, tenantId, clientsPage]);

  useEffect(() => {
    const request = new AbortController();

    setLoadError(null);
    dot11Service.findAdvertisementAnomaly(uuid, organizationId, tenantId, setAnomaly, setLoadError, request.signal);

    return () => request.abort();
  }, [uuid, organizationId, tenantId, revision]);

  useEffect(() => {
    const request = new AbortController();

    setSsidsFailed(false);
    dot11Service.findAdvertisementAnomalySsids(uuid, organizationId, tenantId, perPage, (ssidsPage - 1) * perPage,
        setSsids, () => setSsidsFailed(true), request.signal);

    return () => request.abort();
  }, [uuid, organizationId, tenantId, ssidsPage, revision]);

  useEffect(() => {
    const request = new AbortController();

    setClientsFailed(false);
    dot11Service.findAdvertisementAnomalyClients(uuid, organizationId, tenantId, perPage,
        (clientsPage - 1) * perPage, setClients, () => setClientsFailed(true), request.signal);

    return () => request.abort();
  }, [uuid, organizationId, tenantId, clientsPage, revision]);

  const firstSeen = anomaly ? anomaly.first_seen : null;
  const lastSeen = anomaly ? anomaly.last_seen : null;

  const pivotTimeRange = useMemo(() => {
    if (!firstSeen || !lastSeen) {
      return null;
    }

    return Absolute(
        moment(firstSeen).subtract(REQUEST_MINUTES, "minutes").toDate(),
        moment(lastSeen).add(1, "minutes").toDate()
    );
  }, [firstSeen, lastSeen]);

  const onDelete = (e) => {
    e.preventDefault();

    if (!confirm(isBeaconSwarm(anomaly)
        ? "Really delete this anomaly? Its BSSIDs count as known to the tap from then on."
        : "Really delete this anomaly? It is recorded again if it is still going on.")) {
      return;
    }

    dot11Service.deleteAdvertisementAnomaly(uuid, organizationId, tenantId, () => {
      toast.success("Anomaly deleted.");
      setDeleted(true);
    });
  }

  if (deleted) {
    return <Navigate to={ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.INDEX} />
  }

  if (loadError && !anomaly) {
    return (
        <div className="alert alert-warning">
          {loadError.response && loadError.response.status === 404
              ? "Anomaly not found." : "The anomaly could not be loaded."}{" "}
          <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.INDEX}>Back to Anomalies</Link>
        </div>
    )
  }

  if (!anomaly) {
    return <LoadingSpinner />
  }

  const type = ADVERTISEMENT_ANOMALY_TYPES[anomaly.anomaly_type];
  const name = advertisementAnomalyTypeToName(anomaly.anomaly_type, anomaly.anomaly_title);
  const swarm = isBeaconSwarm(anomaly);
  const canManage = userHasPermission(user, "dot11_monitoring_manage");

  const exclusionLink = (exclusion) => {
    return (
        <React.Fragment>
          <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.EXCLUSIONS.DETAILS(exclusion.uuid)}>{exclusion.name}</Link>
          {exclusion.enabled ? null : " (disabled)"}
        </React.Fragment>
    )
  }

  const limitNote = (count, limit, noun) => {
    return count >= limit
        ? " Only the first " + numeral(limit).format("0,0") + " " + noun + " of an anomaly are recorded." : null;
  }

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.OVERVIEW}>WiFi</Link></li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.INDEX}>BSSIDs</Link>
                </li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.INDEX}>Anomalies</Link>
                </li>
                <li className="breadcrumb-item active" aria-current="page">{name}</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-8">
            <h1 className="text-break">{name}</h1>
          </div>

          <div className="col-4 text-end">
            <PageActions back={ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.INDEX}>
              {canManage && anomaly.anomaly_type === "MULTIPLE_SSIDS" && anomaly.bssid && !anomaly.exclusion ?
                  <PageAction to={createExclusionLink("bssid", anomaly.bssid.mac.address)}>
                    Exclude BSSID
                  </PageAction> : null}
              {canManage ? <PageAction danger={true} onClick={onDelete}>Delete Anomaly</PageAction> : null}
            </PageActions>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="What Happened"
                                       helpLink={type ? type.helpLink : DETAILS_HELP_LINK}
                                       refreshAction={() => setRevision(new Date())} />

                {type ?
                    <React.Fragment>
                      <p>{type.observed(anomaly)}</p>
                      <p className="mb-0">{type.meaning}</p>
                    </React.Fragment>
                    : <p className="mb-0">This version of the web interface does not know this anomaly type.</p>}
              </div>
            </div>

            {type ?
                <div className="card mt-3">
                  <div className="card-body">
                    <CardTitleWithControls title="Possible False Positives" helpLink={type.helpLink} />

                    <ul className="mb-0">
                      {type.falsePositives.map((falsePositive, i) => <li key={i}>{falsePositive}</li>)}
                    </ul>
                  </div>
                </div> : null}
          </div>

          <div className="col-xl-12 col-xxl-6 mt-3 mt-xxl-0">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Details" helpLink={DETAILS_HELP_LINK} />

                <dl className="mb-0">
                  {anomaly.bssid ?
                      <React.Fragment>
                        <dt>BSSID</dt>
                        <dd>
                          <AutomaticDot11MacAddressLink mac={anomaly.bssid.mac.address}
                                                        type={anomaly.bssid.type}
                                                        addressWithContext={anomaly.bssid.mac} />
                        </dd>
                      </React.Fragment> : null}
                  {anomaly.exclusion ?
                      <React.Fragment>
                        <dt>Exclusion</dt>
                        <dd className="text-break">{exclusionLink(anomaly.exclusion)}</dd>
                      </React.Fragment> : null}
                  <dt>Recorded by Tap</dt>
                  <dd className="text-break">
                    {anomaly.tap_name ? <TapLink uuid={anomaly.tap_uuid} name={anomaly.tap_name} icon={true} />
                        : <span className="text-muted">Unknown</span>}
                  </dd>
                  <dt>First Seen</dt>
                  <dd title={moment(anomaly.first_seen).fromNow()}>{moment(anomaly.first_seen).format()}</dd>
                  <dt>Last Seen</dt>
                  <dd title={moment(anomaly.last_seen).fromNow()}>
                    {moment(anomaly.last_seen).format()}{anomaly.is_active ? " (Ongoing)" : ""}
                  </dd>
                  {swarm ?
                      <React.Fragment>
                        <dt>Networks</dt>
                        <dd>{countAtLimit(anomaly.ssid_count, anomaly.ssid_limit)}</dd>
                        <dt>BSSIDs</dt>
                        <dd>{countAtLimit(anomaly.bssid_count, anomaly.bssid_limit)}</dd>
                        <dt>Fingerprints</dt>
                        <dd>{numeral(anomaly.fingerprint_count).format("0,0")}</dd>
                        <dt>
                          {countsBssids(anomaly) ? "Most New BSSIDs Within 15 Minutes"
                              : "Most New Networks Within 15 Minutes"}
                        </dt>
                        <dd>{countAtLimit(anomaly.peak, anomaly.peak_limit)}</dd>
                        <dt>Detection Threshold</dt>
                        <dd>{swarmThreshold(anomaly)}</dd>
                      </React.Fragment>
                      : <React.Fragment>
                        <dt>Advertised SSIDs</dt>
                        <dd>{countAtLimit(anomaly.ssid_count, anomaly.ssid_limit)}</dd>
                        <dt>Most SSIDs Within 15 Minutes</dt>
                        <dd>{countAtLimit(anomaly.peak, anomaly.peak_limit)}</dd>
                        <dt>Detection Threshold</dt>
                        <dd>{numeral(anomaly.threshold).format("0,0")} SSIDs within 15 minutes</dd>
                      </React.Fragment>}
                  <dt>Requested SSIDs</dt>
                  <dd>{numeral(anomaly.requested_ssid_count).format("0,0")}</dd>
                  <dt>Recorded Beacons</dt>
                  <dd>{numeral(anomaly.beacon_frames).format("0,0")}</dd>
                  <dt>Recorded Probe Responses</dt>
                  <dd>{numeral(anomaly.proberesp_frames).format("0,0")}</dd>
                  {swarm ? null :
                      <React.Fragment>
                        <dt>Frames With SSIDs the Tap Left Out</dt>
                        <dd>{numeral(anomaly.dropped_ssid_frames).format("0,0")}</dd>
                      </React.Fragment>}
                  <dt>Clients</dt>
                  <dd className="mb-0">{countAtLimit(anomaly.client_count, anomaly.client_limit)}</dd>
                </dl>
              </div>
            </div>
          </div>
        </div>

        {swarm && anomaly.fingerprints && anomaly.fingerprints.length > 0 ?
            <div className="row mt-3">
              <div className="col-md-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Fingerprints" helpLink={DETAILS_HELP_LINK} />

                    {anomaly.fingerprints.length >= FINGERPRINT_LIMIT ?
                        <p className="text-muted">
                          The table shows the {FINGERPRINT_LIMIT} fingerprints with the most networks.
                        </p> : null}

                    <table className="table table-sm table-hover table-striped mb-0">
                      <thead>
                      <tr>
                        <th>Fingerprint</th>
                        <th>Networks</th>
                        <th>BSSIDs</th>
                        <th>Other Beacon Swarms</th>
                        <th>Exclusion</th>
                      </tr>
                      </thead>
                      <tbody>
                      {anomaly.fingerprints.map((fingerprint) => {
                        return (
                            <tr key={fingerprint.fingerprint}>
                              <td>
                                <AccessPointFingerprint fingerprint={fingerprint.fingerprint}
                                                        timeRange={pivotTimeRange} />
                              </td>
                              <td>{numeral(fingerprint.networks).format("0,0")}</td>
                              <td>{numeral(fingerprint.bssids).format("0,0")}</td>
                              <td>
                                <PivotLink to={beaconSwarmsWithFingerprintLink(fingerprint.fingerprint)}>
                                  Beacon Swarms
                                </PivotLink>
                              </td>
                              <td className="text-break">
                                {fingerprint.exclusion ? exclusionLink(fingerprint.exclusion)
                                    : (canManage ?
                                        <Link to={createExclusionLink("fingerprint", fingerprint.fingerprint)}>
                                          Create Exclusion
                                        </Link>
                                        : <span className="text-muted">None</span>)}
                              </td>
                            </tr>
                        )
                      })}
                      </tbody>
                    </table>
                  </div>
                </div>
              </div>
            </div> : null}

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title={swarm ? "Networks" : "Advertised SSIDs"}
                                       helpLink={DETAILS_HELP_LINK}
                                       refreshAction={() => setRevision(new Date())} />

                {swarm ?
                    <p className="text-muted">
                      The tap recorded the BSSIDs of these networks for the first time during the anomaly.
                      {limitNote(anomaly.ssid_count, anomaly.ssid_limit, "networks")}
                      {anomaly.bssid_count >= anomaly.bssid_limit
                          ? " After the first " + numeral(anomaly.bssid_limit).format("0,0") + " BSSIDs of an "
                            + "anomaly, at most " + BSSIDS_PER_NETWORK + " are recorded per network." : null}
                    </p>
                    : <p className="text-muted">
                      The tap recorded these SSIDs in beacons and probe responses sent from this address.
                      {limitNote(anomaly.ssid_count, anomaly.ssid_limit, "SSIDs")}
                    </p>}

                <AdvertisementAnomalySsidsTable key={uuid}
                                                swarm={swarm}
                                                ssids={ssids}
                                                failed={ssidsFailed}
                                                page={ssidsPage}
                                                setPage={setSsidsPage}
                                                perPage={perPage}
                                                timeRange={pivotTimeRange} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Clients"
                                       helpLink={DETAILS_HELP_LINK}
                                       refreshAction={() => setRevision(new Date())} />

                {swarm ?
                    <p className="text-muted">
                      These clients sent authentication, association or data frames to one of the networks, or
                      received probe responses from one. A tap that hops channels records only some connection
                      attempts. The table lists up to {SSIDS_PER_CLIENT} SSIDs per client and column. SSIDs that
                      a client asked for and was answered with are listed first in both columns. SSIDs in grey are
                      in one of the two lists only.
                      {limitNote(anomaly.client_count, anomaly.client_limit, "clients")}
                    </p>
                    : <p className="text-muted">
                      These clients received probe responses from this BSSID or exchanged data frames with it. The
                      table lists up to {SSIDS_PER_CLIENT} SSIDs per client and column. SSIDs that a client asked
                      for and was answered with are listed first in both columns. SSIDs in grey are in one of the
                      two lists only.
                      {limitNote(anomaly.client_count, anomaly.client_limit, "clients")}
                    </p>}

                <AdvertisementAnomalyClientsTable swarm={swarm}
                                                  clients={clients}
                                                  failed={clientsFailed}
                                                  page={clientsPage}
                                                  setPage={setClientsPage}
                                                  perPage={perPage} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
