import React, {useContext, useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import {toast} from "react-toastify";
import ApiRoutes from "../../../../../util/ApiRoutes";
import usePageTitle from "../../../../../util/UsePageTitle";
import useSelectedTenant from "../../../../system/tenantselector/useSelectedTenant";
import LoadingSpinner from "../../../../misc/LoadingSpinner";
import CardTitleWithControls from "../../../../shared/CardTitleWithControls";
import PageActions, {PageAction} from "../../../../shared/PageActions";
import PivotLink from "../../../../shared/PivotLink";
import {Presets} from "../../../../shared/timerange/TimeRange";
import Dot11Service from "../../../../../services/Dot11Service";
import {UserContext} from "../../../../../App";
import {userHasPermission} from "../../../../../util/Tools";
import {advertisementAnomalyTypeToName} from "../AdvertisementAnomalyTypes";
import {advertisementAnomaliesLink, beaconSwarmsWithFingerprintLink} from "../AdvertisementAnomalyLinks";
import AdvertisementExclusionValue from "./AdvertisementExclusionValue";

const dot11Service = new Dot11Service();

const HELP_LINK = "https://go.nzyme.org/wifi-advertisement-anomalies-exclusions";

export default function AdvertisementExclusionDetailsPage() {

  const {uuid} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const canEdit = userHasPermission(user, "dot11_monitoring_manage");

  const [exclusion, setExclusion] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [toggling, setToggling] = useState(false);
  const [redirect, setRedirect] = useState(false);
  const [revision, setRevision] = useState(new Date());

  usePageTitle(exclusion ? `Advertisement Anomaly Exclusion: ${exclusion.name}` : "Advertisement Anomaly Exclusion");

  useEffect(() => setExclusion(null), [uuid, organizationId, tenantId]);

  useEffect(() => {
    const request = new AbortController();

    setLoadError(null);
    dot11Service.findAdvertisementExclusion(uuid, organizationId, tenantId, setExclusion, setLoadError,
        request.signal);

    return () => request.abort();
  }, [uuid, organizationId, tenantId, revision]);

  // The button stays locked until the page shows the new state, or the reload failed.
  useEffect(() => setToggling(false), [exclusion, loadError]);

  const back = canEdit ? ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS : ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.INDEX;

  const onToggleEnabled = (e) => {
    e.preventDefault();

    if (toggling) {
      return;
    }

    if (exclusion.enabled && !confirm("Really disable this exclusion? The detection records anomalies about what "
        + "it leaves out again.")) {
      return;
    }

    setToggling(true);
    dot11Service.setAdvertisementExclusionEnabled(uuid, organizationId, tenantId, !exclusion.enabled, () => {
      toast.success(exclusion.enabled ? "Exclusion disabled." : "Exclusion enabled.");
      setRevision(new Date());
    }, () => {
      toast.error(exclusion.enabled ? "The exclusion could not be disabled." : "The exclusion could not be enabled.");
      setToggling(false);
    });
  }

  const onDelete = (e) => {
    e.preventDefault();

    if (!confirm("Really delete this exclusion? The detection records anomalies about what it leaves out again.")) {
      return;
    }

    dot11Service.deleteAdvertisementExclusion(uuid, organizationId, tenantId, () => {
      toast.success("Exclusion deleted.");
      setRedirect(true);
    });
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS} />
  }

  if (loadError && !exclusion) {
    return (
        <div className="alert alert-warning">
          {loadError.response && loadError.response.status === 404
              ? "Exclusion not found." : "The exclusion could not be loaded."}{" "}
          <Link to={back}>{canEdit ? "Back to Settings" : "Back to Anomalies"}</Link>
        </div>
    )
  }

  if (!exclusion) {
    return <LoadingSpinner />
  }

  const byBssid = !!exclusion.bssid;
  const matchesKnown = exclusion.match_count !== null && exclusion.match_count !== undefined;

  const anomaliesLink = byBssid
      ? advertisementAnomaliesLink(exclusion.bssid.mac.address, exclusion.applies_to, Presets.ALL_TIME)
      : beaconSwarmsWithFingerprintLink(exclusion.fingerprint, Presets.ALL_TIME);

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
                  {canEdit ? <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS}>Settings</Link> : "Settings"}
                </li>
                <li className="breadcrumb-item active text-break" aria-current="page">{exclusion.name}</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-6">
            <h1 className="text-break">Exclusion &quot;{exclusion.name}&quot;</h1>
          </div>

          <div className="col-6 text-end">
            <PageActions back={back}>
              {canEdit ?
                  <PageAction to={ApiRoutes.DOT11.NETWORKS.BSSIDS.EXCLUSIONS.EDIT(exclusion.uuid)}>
                    Edit
                  </PageAction> : null}
            </PageActions>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Details" helpLink={HELP_LINK} />

                <dl className="mb-0">
                  <dt>Name</dt>
                  <dd className="text-break">{exclusion.name}</dd>
                  <dt>Description</dt>
                  <dd>
                    {exclusion.description ?
                        <span className="text-break" style={{whiteSpace: "pre-wrap"}}>{exclusion.description}</span>
                        : <span className="text-muted">No description.</span>}
                  </dd>
                  <dt>Detection</dt>
                  <dd>{advertisementAnomalyTypeToName(exclusion.applies_to)}</dd>
                  <dt>{byBssid ? "Excluded BSSID" : "Excluded Fingerprint"}</dt>
                  <dd><AdvertisementExclusionValue exclusion={exclusion} /></dd>
                  <dt>Status</dt>
                  <dd>{exclusion.enabled ? "Enabled" : <span className="text-warning">Disabled</span>}</dd>
                  {exclusion.created_by_name ?
                      <React.Fragment>
                        <dt>Created By</dt>
                        <dd className="text-break">{exclusion.created_by_name}</dd>
                      </React.Fragment> : null}
                  <dt>Created</dt>
                  <dd title={moment(exclusion.created_at).fromNow()}>{moment(exclusion.created_at).format()}</dd>
                  <dt>Last Updated</dt>
                  <dd className="mb-0" title={moment(exclusion.updated_at).fromNow()}>
                    {moment(exclusion.updated_at).format()}
                  </dd>
                </dl>
              </div>
            </div>
          </div>

          <div className="col-xl-12 col-xxl-6 mt-3 mt-xxl-0">
            {matchesKnown ?
                <div className="card mb-3">
                  <div className="card-body">
                    <CardTitleWithControls title="Matches"
                                           helpLink={HELP_LINK}
                                           refreshAction={() => setRevision(new Date())} />

                    <dl className="mb-0">
                      <dt>Matches</dt>
                      <dd>{numeral(exclusion.match_count).format("0,0")}</dd>
                      <dt>Last Match</dt>
                      <dd className="mb-0">
                        {exclusion.last_matched_at ?
                            <span title={moment(exclusion.last_matched_at).fromNow()}>
                              {moment(exclusion.last_matched_at).format()}
                            </span>
                            : <span className="text-muted">Never</span>}
                      </dd>
                    </dl>
                  </div>
                </div> : null}

            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Recorded Anomalies"
                                       helpLink={HELP_LINK}
                                       refreshAction={() => setRevision(new Date())} />

                <p className={exclusion.matching_anomalies > 0 ? "" : "mb-0"}>
                  {exclusion.matching_anomalies === 0 ? "No recorded anomaly is"
                      : (exclusion.matching_anomalies === 1 ? "1 recorded anomaly is"
                          : numeral(exclusion.matching_anomalies).format("0,0") + " recorded anomalies are")}{" "}
                  about this {byBssid ? "BSSID" : "fingerprint"} at all taps you can access. An exclusion does
                  not change anomalies that are recorded already.
                </p>

                {exclusion.matching_anomalies > 0 ?
                    <PivotLink to={anomaliesLink}>
                      {byBssid ? "Anomalies of This BSSID" : "Beacon Swarms With This Fingerprint"}
                    </PivotLink> : null}
              </div>
            </div>

            {canEdit ?
                <div className="row mt-3">
                  <div className="col-6">
                    <div className="card">
                      <div className="card-body">
                        <CardTitleWithControls title={exclusion.enabled ? "Disable Exclusion" : "Enable Exclusion"}
                                               helpLink={HELP_LINK}
                                               slim={true} />

                        <p>
                          {exclusion.enabled ?
                              "A disabled exclusion is kept but no longer applied."
                              : "An enabled exclusion applies from the next run of the detection, within a minute."}
                        </p>

                        <button className={"btn btn-sm " + (exclusion.enabled ? "btn-warning" : "btn-success")}
                                disabled={toggling}
                                onClick={onToggleEnabled}>
                          {exclusion.enabled ? "Disable Exclusion" : "Enable Exclusion"}
                        </button>
                      </div>
                    </div>
                  </div>

                  <div className="col-6">
                    <div className="card">
                      <div className="card-body">
                        <CardTitleWithControls title="Delete Exclusion" helpLink={HELP_LINK} slim={true} />

                        <button className="btn btn-sm btn-danger" onClick={onDelete}>Delete Exclusion</button>
                      </div>
                    </div>
                  </div>
                </div> : null}
          </div>
        </div>
      </React.Fragment>
  )

}
