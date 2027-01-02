import React, {useContext, useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import moment from "moment";
import {toast} from "react-toastify";
import {UserContext} from "../../../App";
import ApiRoutes from "../../../util/ApiRoutes";
import usePageTitle from "../../../util/UsePageTitle";
import {userHasPermission} from "../../../util/Tools";
import MonitorsService from "../../../services/MonitorsService";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import LoadingSpinner from "../../misc/LoadingSpinner";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import PageActions, {PageAction} from "../../shared/PageActions";
import PivotsDrawer from "../../shared/PivotsDrawer";
import {pivotGroups} from "../../shared/exclusions/ExclusionPivots";
import AppliedFilterList from "../../shared/filtering/AppliedFilterList";
import reconstructFromNodeData from "../../shared/filtering/FilterReconstructor";
import monitorTypeToFilterFields from "../shared/MonitorFilterFields";
import monitorTypeToSearchLink from "../shared/MonitorReplay";
import requiredUserPermissionForMonitorWriteAccess from "../shared/MonitorUserPermission";
import {CONNECT_MONITORS_HELP_LINKS, MonitorBreadcrumbs} from "../shared/MonitorNavigation";
import {notFound, refusalMessage} from "../shared/MonitorFormat";

const monitorsService = new MonitorsService();

const HELP_LINK = CONNECT_MONITORS_HELP_LINKS.EXCLUSIONS;

export default function MonitorExclusionDetailsPage() {

  const {id, uuid} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);

  const [monitor, setMonitor] = useState(null);
  const [exclusion, setExclusion] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [toggling, setToggling] = useState(false);
  const [redirect, setRedirect] = useState(false);
  const [revision, setRevision] = useState(new Date());

  usePageTitle(exclusion ? `Monitor Exclusion: ${exclusion.name}` : "Monitor Exclusion");

  useEffect(() => {
    setMonitor(null);
    setExclusion(null);
  }, [id, uuid, organizationId, tenantId]);

  useEffect(() => {
    const request = new AbortController();

    monitorsService.findOne(id, organizationId, tenantId, setMonitor, setLoadError, request.signal);

    return () => request.abort();
  }, [id, organizationId, tenantId]);

  useEffect(() => {
    const request = new AbortController();

    setLoadError(null);
    monitorsService.findExclusion(id, uuid, setExclusion, (error) => {
      if (notFound(error)) {
        setExclusion(null);
      }

      setLoadError(error);
    }, request.signal);

    return () => request.abort();
  }, [id, uuid, organizationId, tenantId, revision]);

  useEffect(() => setToggling(false), [exclusion, loadError]);

  const back = ApiRoutes.ALERTS.MONITORS.DETAILS(id);

  const onToggleEnabled = (e) => {
    e.preventDefault();

    if (toggling) {
      return;
    }

    if (exclusion.enabled && !confirm("Really disable this exclusion? The monitor counts what it leaves out again.")) {
      return;
    }

    setToggling(true);
    monitorsService.setExclusionEnabled(id, uuid, !exclusion.enabled, () => {
      toast.success(exclusion.enabled ? "Exclusion disabled." : "Exclusion enabled.");
      setRevision(new Date());
    }, (error) => {
      toast.error(refusalMessage(error,
        exclusion.enabled ? "The exclusion could not be disabled." : "The exclusion could not be enabled."));
      setRevision(new Date());
    });
  }

  const onDelete = (e) => {
    e.preventDefault();

    if (!confirm("Really delete this exclusion? The monitor counts what it leaves out again.")) {
      return;
    }

    monitorsService.deleteExclusion(id, uuid, () => {
      toast.success("Exclusion deleted.");
      setRedirect(true);
    }, (error) => {
      toast.error(refusalMessage(error, "The exclusion could not be deleted."));
      setRevision(new Date());
    });
  }

  if (redirect) {
    return <Navigate to={back} />
  }

  if (loadError && (!exclusion || !monitor)) {
    return (
      <div className="alert alert-warning">
        {loadError.response && loadError.response.status === 404
          ? "Exclusion not found." : "The exclusion could not be loaded."}{" "}
        <Link to={back}>Back to Monitor</Link>
      </div>
    )
  }

  if (!monitor || !exclusion) {
    return <LoadingSpinner />
  }

  const canEdit = userHasPermission(user, requiredUserPermissionForMonitorWriteAccess(monitor.type));
  const fields = monitorTypeToFilterFields(monitor.type);

  const pivots = pivotGroups([{
    title: "Monitor",
    links: [
      {title: "Monitor of This Exclusion", to: back},
      {title: "What the Monitor Counts", to: monitorTypeToSearchLink(monitor)}
    ]
  }]);

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-12">
          <MonitorBreadcrumbs type={monitor.type}>
            <li className="breadcrumb-item text-break"><Link to={back}>{monitor.name}</Link></li>
            <li className="breadcrumb-item">Exclusions</li>
            <li className="breadcrumb-item active text-break" aria-current="page">{exclusion.name}</li>
          </MonitorBreadcrumbs>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-6">
          <h1 className="text-break">Monitor Exclusion &quot;{exclusion.name}&quot;</h1>
        </div>

        <div className="col-6 text-end">
          <PageActions back={back} help={HELP_LINK}>
            {canEdit ?
              <React.Fragment>
                <PageAction to={ApiRoutes.ALERTS.MONITORS.EXCLUSIONS.EDIT(id, exclusion.uuid)}>Edit</PageAction>
                <PageAction onClick={onToggleEnabled} disabled={toggling}>
                  {exclusion.enabled ? "Disable Exclusion" : "Enable Exclusion"}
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
                <dt>Monitor</dt>
                <dd className="text-break"><Link to={back}>{monitor.name}</Link></dd>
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
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Exclusion Criteria" helpLink={HELP_LINK} />

              <AppliedFilterList filters={reconstructFromNodeData(JSON.parse(exclusion.filters), fields)}
                                 hideHeadline={true} />
            </div>
          </div>
        </div>
      </div>

      <PivotsDrawer groups={pivots} title="Pivot: Monitor of this exclusion" />
    </React.Fragment>
  )

}
