import React, {useContext, useEffect, useMemo, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import {toast} from "react-toastify";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import {UserContext} from "../../../App";
import {userHasPermission} from "../../../util/Tools";
import usePageTitle from "../../../util/UsePageTitle";
import ApiRoutes from "../../../util/ApiRoutes";
import LoadingSpinner from "../../misc/LoadingSpinner";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import PageActions, {PageAction} from "../../shared/PageActions";
import AutomaticDot11MacAddressLink from "../../shared/context/macs/AutomaticDot11MacAddressLink";
import {Absolute, Presets} from "../../shared/timerange/TimeRange";
import BanditDeviceId from "./BanditDeviceId";
import Dot11Service from "../../../services/Dot11Service";
import {banditSourceToName} from "./BanditSources";
import {
  BANDITS_HELP_LINKS,
  banditDefinitionLink,
  banditDetectionsLink,
  banditDetectionsOfBssidLink,
  banditDetectionsOfDeviceLink,
  createBanditExclusionLink
} from "./BanditLinks";
import BanditSightingsTable from "./BanditSightingsTable";
import BanditAdvertisedSsidsTable from "./BanditAdvertisedSsidsTable";
import BanditSendersTable from "./BanditSendersTable";
import BanditDetectionActiveIndicator from "./BanditDetectionActiveIndicator";
import BanditDetectionLocation from "./BanditDetectionLocation";
import SignalStrength from "../../shared/SignalStrength";
import PivotsDrawer from "../../shared/PivotsDrawer";

const dot11Service = new Dot11Service();

export default function BanditDetectionDetailsPage() {

  const {uuid} = useParams();

  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);

  const [details, setDetails] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [revision, setRevision] = useState(new Date());
  const [deleted, setDeleted] = useState(false);

  usePageTitle(details ? "Detected Bandit: " + details.detection.bandit_name : "Detected Bandit");

  useEffect(() => setDetails(null), [uuid, organizationId, tenantId]);

  useEffect(() => {
    const request = new AbortController();

    setLoadError(null);
    dot11Service.findBanditDetection(uuid, organizationId, tenantId, setDetails, setLoadError, request.signal);

    return () => request.abort();
  }, [uuid, organizationId, tenantId, revision]);

  const firstSeen = details ? details.detection.first_seen : null;
  const lastSeen = details ? details.detection.last_seen : null;

  const pivotTimeRange = useMemo(() => {
    if (!firstSeen || !lastSeen) {
      return null;
    }

    return Absolute(moment(firstSeen).subtract(1, "minutes").toDate(), moment(lastSeen).add(1, "minutes").toDate());
  }, [firstSeen, lastSeen]);

  const onDelete = (e) => {
    e.preventDefault();

    if (!confirm("Really delete this detection? It is recorded again if the bandit is still in range.")) {
      return;
    }

    dot11Service.deleteBanditDetection(uuid, organizationId, tenantId, () => {
      toast.success("Detection deleted.");
      setDeleted(true);
    });
  }

  if (deleted) {
    return <Navigate to={ApiRoutes.DOT11.BANDITS.INDEX} />
  }

  if (loadError && !details) {
    return (
        <div className="alert alert-warning">
          {loadError.response && loadError.response.status === 404
              ? "Detection not found." : "The detection could not be loaded."}{" "}
          <Link to={ApiRoutes.DOT11.BANDITS.INDEX}>Back to Detected Bandits</Link>
        </div>
    )
  }

  if (!details) {
    return <LoadingSpinner />
  }

  const detection = details.detection;
  const bandit = details.bandit;
  const bssid = detection.bssid.mac.address;
  const canManage = userHasPermission(user, "dot11_monitoring_manage");
  const source = banditSourceToName(detection.bandit_source, detection.bandit_source_title);

  const pivots = [{
    title: "Detected Bandits",
    links: [
      {
        title: "All Detections of This Bandit",
        to: banditDetectionsLink(detection.bandit_source, detection.bandit_id, Presets.ALL_TIME)
      },
      ...(detection.device_id ? [{
        title: "All Detections of This Device",
        to: banditDetectionsOfDeviceLink(detection.device_id, Presets.ALL_TIME)
      }] : []),
      {title: "All Bandits at This BSSID", to: banditDetectionsOfBssidLink(bssid, Presets.ALL_TIME)}
    ]
  }];

  if (!details.same_sender_detections) {
    if (details.senders && details.senders.length > 0) {
      pivots.push({
        title: "Same Sender at Other BSSIDs",
        links: [],
        note: "The senders could not be compared with those of other BSSIDs in time."
      });
    }
  } else if (details.same_sender_detections.length > 0 || details.more_same_sender_detections) {
    const senderName = (id) => {
      const sender = (details.senders || []).find((s) => s.id === id);
      return sender && sender.name ? " (" + sender.name + ")" : "";
    }

    pivots.push({
      title: "Same Sender at Other BSSIDs",
      links: details.same_sender_detections.map((other) => {
        return {
          key: other.detection_uuid,
          title: other.bandit_name + " at " + other.bssid + senderName(other.sender_id),
          to: ApiRoutes.DOT11.BANDITS.DETECTION_DETAILS(other.detection_uuid)
        }
      }),
      note: details.more_same_sender_detections
          ? "More detections share a sender with this one than are listed. The list shows the "
              + numeral(details.same_sender_detections.length).format("0,0") + " that were seen last."
          : null
    });
  }

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.OVERVIEW}>WiFi</Link></li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.DOT11.BANDITS.INDEX}>Detected Bandits</Link>
                </li>
                <li className="breadcrumb-item active text-break" aria-current="page">{detection.bandit_name}</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-8">
            <h1 className="text-break">Detected Bandit &quot;{detection.bandit_name}&quot;</h1>
          </div>

          <div className="col-4 text-end">
            <PageActions back={ApiRoutes.DOT11.BANDITS.INDEX} help={BANDITS_HELP_LINKS.DETECTIONS}>
              {canManage && bandit && detection.device_id ?
                  <PageAction to={createBanditExclusionLink({
                    bandit_source: detection.bandit_source, bandit_id: detection.bandit_id,
                    device_id: detection.device_id
                  })}>
                    Exclude Device From This Bandit
                  </PageAction> : null}
              {canManage && bandit ?
                  <PageAction to={createBanditExclusionLink({
                    bandit_source: detection.bandit_source, bandit_id: detection.bandit_id, bssid: bssid
                  })}>
                    Exclude BSSID From This Bandit
                  </PageAction> : null}
              {canManage ? <PageAction danger={true} onClick={onDelete}>Delete Detection</PageAction> : null}
            </PageActions>
          </div>
        </div>

        {detection.bandit_enabled === false ?
            <div className="row mt-3">
              <div className="col-md-12">
                <div className="alert alert-warning mb-0">
                  <i className="fa-solid fa-triangle-exclamation"></i>{" "}
                  The bandit of this detection is disabled. The detection is no longer updated and does not raise
                  alerts.
                </div>
              </div>
            </div> : null}

        {detection.excluded_by && detection.excluded_by.length > 0 ?
            <div className="row mt-3">
              <div className="col-md-12">
                <div className="alert alert-warning mb-0">
                  <i className="fa-solid fa-triangle-exclamation"></i>{" "}
                  This detection matches {detection.excluded_by.length === 1 ? "the exclusion" : "the exclusions"}{" "}
                  {detection.excluded_by.map((exclusion, i) => (
                      <React.Fragment key={exclusion.uuid}>
                        {i > 0 ? ", " : null}
                        <Link className="alert-link text-break"
                              to={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.DETAILS(exclusion.uuid)}>
                          <bdi>{exclusion.name}</bdi>
                        </Link>
                      </React.Fragment>
                  ))}
                  . It is no longer updated and does not raise alerts.
                </div>
              </div>
            </div> : null}

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Details"
                                       helpLink={BANDITS_HELP_LINKS.DETECTIONS}
                                       refreshAction={() => setRevision(new Date())} />

                <div className="row">
                  <div className="col-md-6">
                    <dl className="mb-0">
                      <dt>Bandit</dt>
                      <dd className="text-break">
                        {canManage && bandit ?
                            <Link to={banditDefinitionLink(detection.bandit_source, detection.bandit_id)}>
                              {detection.bandit_name}
                            </Link>
                            : detection.bandit_name}
                      </dd>
                      <dt>Description</dt>
                      <dd className="text-break" style={{whiteSpace: "pre-wrap"}}>
                        {bandit && bandit.description ? bandit.description : null}
                        {bandit && !bandit.description ? <span className="text-muted">No description.</span> : null}
                        {bandit ? null :
                            <span className="text-muted">
                              The definition is no longer available, so this bandit is no longer detected.
                            </span>}
                      </dd>
                      <dt>Source of the Definition</dt>
                      <dd>{source}</dd>
                      <dt>Matched Rule</dt>
                      <dd className="text-break">{detection.rule_id}</dd>
                      <dt>BSSID</dt>
                      <dd className={detection.device_id ? undefined : "mb-0"}>
                        <AutomaticDot11MacAddressLink mac={bssid}
                                                      type={detection.bssid.type}
                                                      addressWithContext={detection.bssid.mac} />
                      </dd>
                      {detection.device_id ?
                          <React.Fragment>
                            <dt>Device Name</dt>
                            <dd className="text-break">
                              {detection.device_name ? <bdi>{detection.device_name}</bdi>
                                  : <span className="text-muted">None</span>}
                            </dd>
                            <dt>Device ID</dt>
                            <dd className="mb-0"><BanditDeviceId id={detection.device_id} /></dd>
                          </React.Fragment> : null}
                    </dl>
                  </div>

                  <div className="col-md-6">
                    <dl className="mb-0">
                      <dt>Strongest Signal</dt>
                      <dd>
                        {detection.signal_strength === null || detection.signal_strength === undefined
                            ? <span className="text-muted">Unknown</span>
                            : <SignalStrength strength={detection.signal_strength} selectedTapCount={1} />}
                      </dd>
                      <dt>Recorded by Taps</dt>
                      <dd>{numeral(detection.tap_count).format("0,0")}</dd>
                      <dt>First Seen</dt>
                      <dd title={moment(detection.first_seen).fromNow()}>{moment(detection.first_seen).format()}</dd>
                      <dt>Last Seen</dt>
                      <dd className="mb-0" title={moment(detection.last_seen).fromNow()}>
                        <BanditDetectionActiveIndicator active={detection.is_active}
                                                        excluded={detection.is_excluded}
                                                        definitionExists={detection.definition_exists}
                                                        detectionEnabled={detection.detection_enabled}
                                                        banditEnabled={detection.bandit_enabled} />{' '}
                        {moment(detection.last_seen).format()}
                      </dd>
                    </dl>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Advertised SSIDs"
                                       helpLink={BANDITS_HELP_LINKS.DETECTIONS}
                                       refreshAction={() => setRevision(new Date())} />

                <BanditAdvertisedSsidsTable sightings={details.sightings} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Sightings by Tap"
                                       helpLink={BANDITS_HELP_LINKS.DETECTIONS}
                                       refreshAction={() => setRevision(new Date())} />

                <BanditSightingsTable sightings={details.sightings} timeRange={pivotTimeRange} />
              </div>
            </div>
          </div>
        </div>

        {detection.device_id ? null :
            <div className="row mt-3">
              <div className="col-md-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Senders"
                                           helpLink={BANDITS_HELP_LINKS.SENDERS}
                                           refreshAction={() => setRevision(new Date())} />

                    {details.senders
                        ? <BanditSendersTable senders={details.senders} more={details.more_senders} />
                        : <div className="alert alert-warning mb-0">The senders took too long to load.</div>}
                  </div>
                </div>
              </div>
            </div>}

        <div className="row mt-3">
          <div className="col-md-12">
            <BanditDetectionLocation key={uuid}
                                     uuid={uuid}
                                     organizationId={organizationId}
                                     tenantId={tenantId}
                                     lastSeen={detection.last_seen}
                                     senders={details.senders || []} />
          </div>
        </div>

        <PivotsDrawer groups={pivots} title="Pivot: detected bandits pre-filtered to this detection" />
      </React.Fragment>
  )

}
