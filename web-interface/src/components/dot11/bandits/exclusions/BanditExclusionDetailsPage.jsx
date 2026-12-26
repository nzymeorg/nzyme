import React, {useContext, useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import {toast} from "react-toastify";
import ApiRoutes from "../../../../util/ApiRoutes";
import usePageTitle from "../../../../util/UsePageTitle";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import PageActions, {PageAction} from "../../../shared/PageActions";
import PivotsDrawer from "../../../shared/PivotsDrawer";
import {pivotGroups} from "../../../shared/exclusions/ExclusionPivots";
import AutomaticDot11MacAddressLink from "../../../shared/context/macs/AutomaticDot11MacAddressLink";
import {Presets} from "../../../shared/timerange/TimeRange";
import Dot11Service from "../../../../services/Dot11Service";
import {UserContext} from "../../../../App";
import {userHasPermission} from "../../../../util/Tools";
import AccessPointFingerprint from "../../fingerprints/AccessPointFingerprint";
import BanditDeviceId from "../BanditDeviceId";
import {
  BANDITS_HELP_LINKS,
  banditDefinitionLink,
  banditDetectionsLink,
  banditDetectionsOfBssidLink,
  banditDetectionsOfDeviceLink,
  banditDetectionsOfFingerprintLink,
  banditDetectionsOfSsidLink
} from "../BanditLinks";
import {banditSourceToName} from "../BanditSources";

const dot11Service = new Dot11Service();

const ANY = <span className="text-muted">Any</span>;

export default function BanditExclusionDetailsPage() {

  const {uuid} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const canEdit = userHasPermission(user, "dot11_monitoring_manage");

  const [exclusion, setExclusion] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [toggling, setToggling] = useState(false);
  const [applying, setApplying] = useState(false);
  const [redirect, setRedirect] = useState(false);
  const [revision, setRevision] = useState(new Date());

  usePageTitle(exclusion ? `Bandit Exclusion: ${exclusion.name}` : "Bandit Exclusion");

  useEffect(() => setExclusion(null), [uuid, organizationId, tenantId]);

  useEffect(() => {
    const request = new AbortController();

    setLoadError(null);
    dot11Service.findBanditExclusion(uuid, organizationId, tenantId, setExclusion, setLoadError, request.signal);

    return () => request.abort();
  }, [uuid, organizationId, tenantId, revision]);

  useEffect(() => {
    setToggling(false);
    setApplying(false);
  }, [exclusion, loadError]);

  const back = ApiRoutes.DOT11.BANDITS.EXCLUSIONS.INDEX;

  const onToggleEnabled = (e) => {
    e.preventDefault();

    if (toggling) {
      return;
    }

    if (exclusion.enabled && !confirm("Really disable this exclusion? What it leaves out is detected again.")) {
      return;
    }

    setToggling(true);
    dot11Service.setBanditExclusionEnabled(uuid, organizationId, tenantId, !exclusion.enabled, () => {
      toast.success(exclusion.enabled ? "Exclusion disabled." : "Exclusion enabled.");
      setRevision(new Date());
    }, () => {
      toast.error(exclusion.enabled ? "The exclusion could not be disabled." : "The exclusion could not be enabled.");
      setToggling(false);
    });
  }

  const onApply = (e) => {
    e.preventDefault();

    const matching = exclusion.impact.matching_detections;
    if (applying || !confirm("Delete the " + numeral(matching).format("0,0") + " existing " +
        (matching === 1 ? "detection" : "detections") + " matching this exclusion now? This cannot be undone.")) {
      return;
    }

    setApplying(true);
    dot11Service.applyBanditExclusion(uuid, organizationId, tenantId, (response) => {
      toast.success("Deleted " + numeral(response.data.deleted).format("0,0") + " " +
          (response.data.deleted === 1 ? "detection" : "detections") + ".");
      setRevision(new Date());
    }, () => {
      toast.error("The matching detections could not be deleted.");
      setApplying(false);
    });
  }

  const onDelete = (e) => {
    e.preventDefault();

    if (!confirm("Really delete this exclusion? What it leaves out is detected again.")) {
      return;
    }

    dot11Service.deleteBanditExclusion(uuid, organizationId, tenantId, () => {
      toast.success("Exclusion deleted.");
      setRedirect(true);
    });
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.INDEX} />
  }

  if (loadError && !exclusion) {
    return (
        <div className="alert alert-warning">
          {loadError.response && loadError.response.status === 404
              ? "Exclusion not found." : "The exclusion could not be loaded."}{" "}
          <Link to={back}>Back to Bandit Exclusions</Link>
        </div>
    )
  }

  if (!exclusion) {
    return <LoadingSpinner />
  }

  const matchesKnown = exclusion.match_count !== null && exclusion.match_count !== undefined;
  const hasMatches = !!exclusion.impact && exclusion.impact.matching_detections > 0;

  const pivots = pivotGroups([
    {
      title: "Detected Bandits",
      links: [
        exclusion.bandit_id ? {
          title: "Detections of This Bandit",
          to: banditDetectionsLink(exclusion.bandit_source, exclusion.bandit_id, Presets.ALL_TIME)
        } : null,
        exclusion.bssid ? {
          title: "Detections at This BSSID",
          to: banditDetectionsOfBssidLink(exclusion.bssid.mac.address, Presets.ALL_TIME)
        } : null,
        exclusion.ssid ? {
          title: "Detections With This SSID",
          to: banditDetectionsOfSsidLink(exclusion.ssid, Presets.ALL_TIME)
        } : null,
        exclusion.fingerprint ? {
          title: "Detections With This Fingerprint",
          to: banditDetectionsOfFingerprintLink(exclusion.fingerprint, Presets.ALL_TIME)
        } : null,
        exclusion.device_id ? {
          title: "Detections of This Device",
          to: banditDetectionsOfDeviceLink(exclusion.device_id, Presets.ALL_TIME)
        } : null
      ]
    }
  ]);

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.OVERVIEW}>WiFi</Link></li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.INDEX}>Bandit Exclusions</Link>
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
            <PageActions back={back} help={BANDITS_HELP_LINKS.EXCLUSIONS}>
              {canEdit ?
                  <React.Fragment>
                    <PageAction to={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.EDIT(exclusion.uuid)}>
                      Edit
                    </PageAction>
                    <PageAction onClick={onToggleEnabled} disabled={toggling}>
                      {exclusion.enabled ? "Disable Exclusion" : "Enable Exclusion"}
                    </PageAction>
                    <PageAction onClick={onApply} danger={true} disabled={!hasMatches || applying}>
                      Delete Matching Detections
                    </PageAction>
                    <PageAction onClick={onDelete} danger={true}>Delete Exclusion</PageAction>
                  </React.Fragment>
                  : null}
            </PageActions>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Details"
                                       helpLink={BANDITS_HELP_LINKS.EXCLUSIONS}
                                       refreshAction={() => setRevision(new Date())} />

                <dl className="mb-0">
                  <dt>Name</dt>
                  <dd className="text-break">{exclusion.name}</dd>
                  <dt>Description</dt>
                  <dd>
                    {exclusion.description ?
                        <span className="text-break" style={{whiteSpace: "pre-wrap"}}>{exclusion.description}</span>
                        : <span className="text-muted">No description.</span>}
                  </dd>
                  <dt>Status</dt>
                  <dd>{exclusion.enabled ? "Enabled" : <span className="text-warning">Disabled</span>}</dd>
                  {exclusion.created_by_name ?
                      <React.Fragment>
                        <dt>Created By</dt>
                        <dd className="text-break">{exclusion.created_by_name}</dd>
                      </React.Fragment> : null}
                  <dt>Matching Existing Detections</dt>
                  <dd>
                    {exclusion.impact ?
                        numeral(exclusion.impact.matching_detections).format("0,0")
                        : <span className="text-muted">Could not be counted in time</span>}
                  </dd>
                  <dt>Created</dt>
                  <dd title={moment(exclusion.created_at).fromNow()}>{moment(exclusion.created_at).format()}</dd>
                  <dt>Last Updated</dt>
                  <dd className="mb-0" title={moment(exclusion.updated_at).fromNow()}>
                    {moment(exclusion.updated_at).format()}
                  </dd>
                </dl>
              </div>
            </div>

            {matchesKnown ?
                <div className="card mt-3">
                  <div className="card-body">
                    <CardTitleWithControls title="Matches"
                                           helpLink={BANDITS_HELP_LINKS.EXCLUSIONS}
                                           refreshAction={() => setRevision(new Date())} />

                    <p className="text-muted">
                      Matches that are less than 15 minutes apart count as one.
                    </p>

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
          </div>

          <div className="col-xl-12 col-xxl-6 mt-3 mt-xxl-0">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Exclusion Criteria" helpLink={BANDITS_HELP_LINKS.EXCLUSIONS} />

                <p className="text-muted">
                  The exclusion applies to a detection that matches all of these values.
                </p>

                <dl className="mb-0">
                  <dt>Bandit</dt>
                  <dd className="text-break">
                    {exclusion.bandit_id ?
                        <React.Fragment>
                          {canEdit ?
                              <Link to={banditDefinitionLink(exclusion.bandit_source, exclusion.bandit_id)}>
                                {exclusion.bandit_name}
                              </Link>
                              : exclusion.bandit_name}{" "}
                          ({banditSourceToName(exclusion.bandit_source, exclusion.bandit_source_title)})
                        </React.Fragment> : ANY}
                  </dd>
                  <dt>BSSID</dt>
                  <dd>
                    {exclusion.bssid ?
                        <AutomaticDot11MacAddressLink mac={exclusion.bssid.mac.address}
                                                      type={exclusion.bssid.type}
                                                      addressWithContext={exclusion.bssid.mac} />
                        : ANY}
                  </dd>
                  <dt>SSID</dt>
                  <dd className="text-break">{exclusion.ssid ? <bdi>{exclusion.ssid}</bdi> : ANY}</dd>
                  <dt>Fingerprint</dt>
                  <dd>
                    {exclusion.fingerprint ? <AccessPointFingerprint fingerprint={exclusion.fingerprint} /> : ANY}
                  </dd>
                  <dt>Device ID</dt>
                  <dd className="mb-0">
                    {exclusion.device_id ? <BanditDeviceId id={exclusion.device_id} /> : ANY}
                  </dd>
                </dl>
              </div>
            </div>
          </div>
        </div>

        {pivots.length > 0 ?
            <PivotsDrawer groups={pivots} title="Pivot: detected bandits pre-filtered to the criteria of this exclusion" />
            : null}
      </React.Fragment>
  )

}
