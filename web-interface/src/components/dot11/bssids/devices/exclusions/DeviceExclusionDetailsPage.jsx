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
import PivotsDrawer from "../../../../shared/PivotsDrawer";
import {pivotGroups} from "../../../../shared/exclusions/ExclusionPivots";
import {Presets} from "../../../../shared/timerange/TimeRange";
import Dot11Service from "../../../../../services/Dot11Service";
import {UserContext} from "../../../../../App";
import {userHasPermission} from "../../../../../util/Tools";
import {bssidsRecognizedAsLink, DEVICE_DEFINITIONS_HELP_LINKS} from "../DeviceDefinitionLinks";
import {ExcludedBssid, ExcludedDeviceDefinition} from "./DeviceExclusionCriteria";

const dot11Service = new Dot11Service();

const HELP_LINK = DEVICE_DEFINITIONS_HELP_LINKS.EXCLUSIONS;

export default function DeviceExclusionDetailsPage() {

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

  usePageTitle(exclusion ? `Device Definition Exclusion: ${exclusion.name}` : "Device Definition Exclusion");

  useEffect(() => setExclusion(null), [uuid, organizationId, tenantId]);

  useEffect(() => {
    const request = new AbortController();

    setLoadError(null);
    dot11Service.findDeviceExclusion(uuid, organizationId, tenantId, setExclusion, setLoadError, request.signal);

    return () => request.abort();
  }, [uuid, organizationId, tenantId, revision]);

  useEffect(() => {
    setToggling(false);
    setApplying(false);
  }, [exclusion, loadError]);

  const back = canEdit ? ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS : ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.INDEX;

  const onToggleEnabled = (e) => {
    e.preventDefault();

    if (toggling) {
      return;
    }

    if (exclusion.enabled && !confirm("Really disable this exclusion? What it leaves out is recognized again.")) {
      return;
    }

    setToggling(true);
    dot11Service.setDeviceExclusionEnabled(uuid, organizationId, tenantId, !exclusion.enabled, () => {
      toast.success(exclusion.enabled ? "Exclusion disabled." : "Exclusion enabled.");
      setRevision(new Date());
    }, () => {
      toast.error(exclusion.enabled ? "The exclusion could not be disabled." : "The exclusion could not be enabled.");
      setToggling(false);
    });
  }

  const onApply = (e) => {
    e.preventDefault();

    const matching = exclusion.matching_recognitions;
    if (applying || !confirm("Delete the " + numeral(matching).format("0,0") + " existing " +
        (matching === 1 ? "recognition" : "recognitions") + " matching this exclusion now? This cannot be undone.")) {
      return;
    }

    setApplying(true);
    dot11Service.applyDeviceExclusion(uuid, organizationId, tenantId, (response) => {
      toast.success("Deleted " + numeral(response.data.deleted).format("0,0") + " " +
          (response.data.deleted === 1 ? "recognition" : "recognitions") + ".");
      setRevision(new Date());
    }, () => {
      toast.error("The matching recognitions could not be deleted.");
      setApplying(false);
    });
  }

  const onDelete = (e) => {
    e.preventDefault();

    if (!confirm("Really delete this exclusion? What it leaves out is recognized again.")) {
      return;
    }

    dot11Service.deleteDeviceExclusion(uuid, organizationId, tenantId, () => {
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
          <Link to={back}>{canEdit ? "Back to Settings" : "Back to Device Definitions"}</Link>
        </div>
    )
  }

  if (!exclusion) {
    return <LoadingSpinner />
  }

  const matchesKnown = exclusion.match_count !== null && exclusion.match_count !== undefined;

  const pivots = pivotGroups([{
    title: "Recognized BSSIDs",
    links: [
      exclusion.bssid ? {
        title: "Devices of This BSSID",
        to: ApiRoutes.DOT11.NETWORKS.BSSIDS.DETAILS(exclusion.bssid.mac.address)
      } : null,
      exclusion.definition_available ? {
        title: "BSSIDs Recognized as This Device",
        to: bssidsRecognizedAsLink(exclusion.definition_name, Presets.ALL_TIME)
      } : null
    ]
  }]);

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
            <h1 className="text-break">Device Definition Exclusion &quot;{exclusion.name}&quot;</h1>
          </div>

          <div className="col-6 text-end">
            <PageActions back={back} help={HELP_LINK}>
              {canEdit ?
                  <React.Fragment>
                    <PageAction to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.EXCLUSIONS.EDIT(exclusion.uuid)}>
                      Edit
                    </PageAction>
                    <PageAction onClick={onToggleEnabled} disabled={toggling}>
                      {exclusion.enabled ? "Disable Exclusion" : "Enable Exclusion"}
                    </PageAction>
                    <PageAction onClick={onApply} danger={true}
                                disabled={!exclusion.matching_recognitions || applying}>
                      Delete Matching Recognitions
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
                                       helpLink={HELP_LINK}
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
                  <dt>Matching Existing Recognitions</dt>
                  <dd>{numeral(exclusion.matching_recognitions).format("0,0")}</dd>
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

            {matchesKnown ?
                <div className="card mt-3">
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
          </div>

          <div className="col-xl-12 col-xxl-6 mt-3 mt-xxl-0">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Exclusion Criteria" helpLink={HELP_LINK} />

                <dl className="mb-0">
                  <dt>Device Definition</dt>
                  <dd className="text-break">
                    <ExcludedDeviceDefinition exclusion={exclusion} />
                    {exclusion.definition_id && !exclusion.definition_available ?
                        <div className="text-muted">This device definition is no longer available.</div> : null}
                  </dd>
                  <dt>BSSID</dt>
                  <dd className="mb-0"><ExcludedBssid exclusion={exclusion} /></dd>
                </dl>
              </div>
            </div>
          </div>
        </div>

        {pivots.length > 0 ?
            <PivotsDrawer groups={pivots} title="Pivot: BSSIDs and devices of this exclusion" /> : null}
      </React.Fragment>
  )

}
