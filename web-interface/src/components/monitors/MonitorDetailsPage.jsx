import React, {useContext, useEffect, useState} from "react";
import usePageTitle from "../../util/UsePageTitle";
import {Navigate, useParams} from "react-router-dom";
import ApiRoutes from "../../util/ApiRoutes";
import LoadingSpinner from "../misc/LoadingSpinner";
import MonitorsService from "../../services/MonitorsService";
import useSelectedTenant from "../system/tenantselector/useSelectedTenant";
import LocationLink from "../shared/locations/LocationLink";
import CardTitleWithControls from "../shared/CardTitleWithControls";
import PageActions, {PageAction} from "../shared/PageActions";
import MonitorStatusIndicator from "./shared/MonitorStatusIndicator";
import MonitorType from "./shared/MonitorType";
import {MonitorAlertingState} from "./shared/MonitorState";
import MonitorNeedsNewerVersion from "./shared/MonitorNeedsNewerVersion";
import numeral from "numeral";
import moment from "moment";
import MonitorTapsTable from "./shared/MonitorTapsTable";
import TapsService from "../../services/TapsService";
import AppliedFilterList from "../shared/filtering/AppliedFilterList";
import reconstructFromNodeData from "../shared/filtering/FilterReconstructor";
import {toast} from "react-toastify";
import monitorTypeToFilterFields from "./shared/MonitorFilterFields";
import monitorTypeToSearchLink from "./shared/MonitorReplay";
import WithPermission from "../misc/WithPermission";
import MonitorDetectionsTimelineTable from "./MonitorDetectionsTimelineTable";
import {capitalizeFirstLetterAndLowercase, userHasPermission} from "../../util/Tools";
import {UserContext} from "../../App";
import {connectLevelToName} from "../../util/ConnectLevels";
import requiredUserPermissionForMonitorWriteAccess from "./shared/MonitorUserPermission";
import {connectIsSetUp, monitorIsProvided} from "./shared/MonitorStatusIndicator";
import {monitorSourceToName} from "./shared/MonitorSource";
import {CONNECT_MONITORS_HELP_LINKS, MonitorBreadcrumbs, monitorsIndexRoute} from "./shared/MonitorNavigation";
import {minutes, notFound, refusalMessage} from "./shared/MonitorFormat";
import {copyToClipboard} from "../../util/Clipboard";
import MonitorExclusionsCard from "./exclusions/MonitorExclusionsCard";

const monitorsService = new MonitorsService();
const tapsService = new TapsService();

export default function MonitorDetailsPage() {

  const {id} = useParams();

  const [organizationId, tenantId] = useSelectedTenant();

  const user = useContext(UserContext);

  const [monitor, setMonitor] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [taps, setTaps] = useState(null);
  const [tapsFailed, setTapsFailed] = useState(false);
  const [toggling, setToggling] = useState(false);
  const [revision, setRevision] = useState(new Date());

  const [redirect, setRedirect] = useState(false);

  usePageTitle(monitor ? `Monitor: ${monitor.name}` : "Monitor Details");

  useEffect(() => setMonitor(null), [id, organizationId, tenantId]);

  useEffect(() => {
    const request = new AbortController();

    setLoadError(null);
    monitorsService.findOne(id, organizationId, tenantId, setMonitor, (error) => {
      if (notFound(error)) {
        setMonitor(null);
      }

      setLoadError(error);
    }, request.signal);

    return () => request.abort();
  }, [id, organizationId, tenantId, revision])

  useEffect(() => setToggling(false), [monitor, loadError]);

  useEffect(() => {
    const request = new AbortController();

    setTapsFailed(false);
    tapsService.findAllTapsHighLevel(organizationId, tenantId, (r) => setTaps(r.data.taps),
      () => setTapsFailed(true), request.signal);

    return () => request.abort();
  }, [organizationId, tenantId]);


  const onDelete = (e) => {
    e.preventDefault();

    if (!confirm("Really delete this monitor?")) {
      return;
    }

    monitorsService.deleteMonitor(monitor.uuid, () => {
      toast.success('Monitor deleted.');
      setRedirect(true);
    }, (error) => {
      toast.error(refusalMessage(error, "The monitor could not be deleted."));
      setRevision(new Date());
    });
  }

  const onToggleEnabled = (e) => {
    e.preventDefault();

    if (toggling) {
      return;
    }

    if (monitor.enabled && !confirm("Really disable this monitor? It is no longer evaluated and raises no alerts.")) {
      return;
    }

    setToggling(true);
    monitorsService.setMonitorEnabled(monitor.uuid, !monitor.enabled, () => {
      toast.success(monitor.enabled ? "Monitor disabled." : "Monitor enabled.");
      setRevision(new Date());
    }, (error) => {
      toast.error(refusalMessage(error,
        monitor.enabled ? "The monitor could not be disabled." : "The monitor could not be enabled."));
      setRevision(new Date());
    });
  }

  const onToggleAlerting = (e) => {
    e.preventDefault();

    if (toggling) {
      return;
    }

    setToggling(true);
    monitorsService.setMonitorAlerting(monitor.uuid, !monitor.alerting_enabled, () => {
      toast.success(monitor.alerting_enabled ? "Alerting disabled." : "Alerting enabled.");
      setRevision(new Date());
    }, (error) => {
      toast.error(refusalMessage(error, "The alerting of the monitor could not be changed."));
      setRevision(new Date());
    });
  }

  const onCopy = (e) => {
    e.preventDefault();

    const copied = {
      id: monitor.connect ? monitor.connect.id : monitor.uuid,
      name: monitor.name,
      description: monitor.description,
      type: monitor.type,
      filters: JSON.parse(monitor.filters),
      trigger_condition: monitor.trigger_condition,
      interval: monitor.interval,
      lookback: monitor.lookback,
      alerting_enabled: monitor.alerting_enabled
    };

    copyToClipboard(JSON.stringify(copied, null, 2))
      .then(() => toast.success("Monitor copied."), () => toast.error("The monitor could not be copied."));
  }

  if (redirect) {
    return <Navigate to={monitorsIndexRoute(monitor.type)} />
  }

  if (loadError && !monitor) {
    return (
      <div className="alert alert-warning">
        {notFound(loadError) ? "Monitor not found." : "The monitor could not be loaded."}
      </div>
    )
  }

  if (!monitor || (taps === null && !tapsFailed)) {
    return <LoadingSpinner />;
  }

  const canManage = userHasPermission(user, requiredUserPermissionForMonitorWriteAccess(monitor.type));
  const connect = monitor.connect;
  const providedByConnect = !!connect && connect.available;

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-7">
          <MonitorBreadcrumbs type={monitor.type}>
            <li className="breadcrumb-item active text-break">{monitor.name}</li>
          </MonitorBreadcrumbs>
        </div>

        <div className="col-md-5">
            <span className="float-end">
              <PageActions back={monitorsIndexRoute(monitor.type)}>
                <PageAction to={monitorTypeToSearchLink(monitor)}>Replay</PageAction>
                {canManage ? <PageAction to={ApiRoutes.ALERTS.MONITORS.EDIT(monitor.uuid)}>Edit</PageAction> : null}
                {canManage ?
                  <PageAction onClick={onToggleEnabled} disabled={toggling}>
                    {monitor.enabled ? "Disable Monitor" : "Enable Monitor"}
                  </PageAction> : null}
                {canManage ?
                  <PageAction onClick={onToggleAlerting} disabled={toggling}>
                    {monitor.alerting_enabled ? "Disable Alerting" : "Enable Alerting"}
                  </PageAction> : null}
                <PageAction onClick={onCopy}>Copy as JSON</PageAction>
                {canManage && !providedByConnect ?
                  <PageAction onClick={onDelete} danger={true}>Delete Monitor</PageAction> : null}
              </PageActions>
            </span>
        </div>
      </div>

      <div className="row">
        <div className="col-md-12">
          <h1 className="text-break">
            <MonitorStatusIndicator monitor={monitor} /> Monitor &quot;{monitor.name}&quot;
          </h1>
        </div>
      </div>

      {monitorIsProvided(monitor) ? null :
        <div className="row mt-3">
          <div className="col-12">
            <div className="alert alert-warning mb-0">
              {connectIsSetUp(monitor) ?
                "Nzyme Connect no longer provides this monitor. The monitor is not evaluated and raises no alerts "
                + "until Nzyme Connect provides it again."
                : "Nzyme Connect is not set up for this Nzyme cluster. The monitor is not evaluated and raises no "
                + "alerts until Nzyme Connect is set up again."}
            </div>
          </div>
        </div>}

      {connect && connect.needs_newer_version ?
        <div className="row mt-3">
          <div className="col-12">
            <MonitorNeedsNewerVersion enabledBefore={true} />
          </div>
        </div> : null}

      <div className="row mt-3">
        <div className="col-6">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Details"
                                     helpLink={connect ? CONNECT_MONITORS_HELP_LINKS.MONITORS : undefined} />

              <dl className="mb-0">
                <dt>Type</dt>
                <dd className="text-bold"><MonitorType type={monitor.type} /></dd>
                <dt>Source</dt>
                <dd>{monitorSourceToName(monitor.source)}</dd>
                {connect && connect.level ?
                  <React.Fragment>
                    <dt>Level</dt>
                    <dd>{connectLevelToName(connect.level)}</dd>
                  </React.Fragment> : null}
                {connect && connect.category ?
                  <React.Fragment>
                    <dt>Category</dt>
                    <dd className="text-break">{connect.category}</dd>
                  </React.Fragment> : null}
                <dt>Description</dt>
                <dd>
                  {monitor.description ?
                    <span className="text-break" style={{whiteSpace: "pre-wrap"}}>{monitor.description}</span>
                    : <span className="text-muted">n/a</span>}
                </dd>
                {connect && connect.guidance ?
                  <React.Fragment>
                    <dt>Guidance</dt>
                    <dd><span className="text-break" style={{whiteSpace: "pre-wrap"}}>{connect.guidance}</span></dd>
                  </React.Fragment> : null}
                <dt>Location</dt>
                <dd><LocationLink id={monitor.location_id} name={monitor.location_name} /></dd>
                <dt>Interval</dt>
                <dd>{minutes(monitor.interval)}</dd>
                <dt>Trigger Condition</dt>
                <dd>More than {numeral(monitor.trigger_condition).format("0,0")} {monitor.trigger_condition === 1 ? "result" : "results"}</dd>
                <dt>Lookback</dt>
                <dd className="mb-0">{minutes(monitor.lookback)}</dd>
              </dl>
            </div>
          </div>
        </div>

        <div className="col-6">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Metadata" />

              <dl className="mb-0">
                <dt>Created at</dt>
                <dd title={moment(monitor.created_at).format()}>{moment(monitor.created_at).fromNow()}</dd>
                <dt>Updated at</dt>
                <dd title={moment(monitor.updated_at).format()}>{moment(monitor.updated_at).fromNow()}</dd>
                <dt>Last Run</dt>
                <dd>
                  {monitor.last_run ? moment(monitor.last_run).format() : <span>Monitor did not run yet</span>}
                  {monitor.evaluation_timed_out ?
                    <div className="text-warning">The last run did not finish in time and counted nothing.</div>
                    : null}
                </dd>
                <dt>Status</dt>
                <dd>{capitalizeFirstLetterAndLowercase(monitor.status)}</dd>
                <dt>Enabled</dt>
                <dd>
                  <span className={monitor.enabled ? "text-success" : "text-warning"}>
                    {monitor.enabled ? "Yes" : "No"}
                  </span>
                </dd>
                <dt>Alerting</dt>
                <dd className="mb-0"><MonitorAlertingState enabled={monitor.alerting_enabled} /></dd>
              </dl>
            </div>
          </div>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Taps" />

              {taps === null ? <div className="alert alert-warning mb-0">The taps could not be loaded.</div>
                : <MonitorTapsTable allTaps={taps} selectedTaps={monitor.taps} />}
            </div>
          </div>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Filters" />

              <AppliedFilterList
                filters={reconstructFromNodeData(JSON.parse(monitor.filters), monitorTypeToFilterFields(monitor.type))}
                hideHeadline={true} />
            </div>
          </div>
        </div>
      </div>

      {connect ?
        <div className="row mt-3">
          <div className="col-12">
            <MonitorExclusionsCard monitor={monitor} canManage={canManage} />
          </div>
        </div> : null}

      <WithPermission permission="alerts_view">
        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Detections Timeline" />

                {monitor.alerting_enabled === false ?
                  <p className="text-muted">
                    The timeline lists the alerts of the monitor. Alerting is disabled, and no alerts are added while
                    it is.
                  </p> : null}

                <MonitorDetectionsTimelineTable monitor={monitor} />
              </div>
            </div>
          </div>
        </div>
      </WithPermission>

    </React.Fragment>
  )

}