import React, {useContext, useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import numeral from "numeral";
import {toast} from "react-toastify";
import {UserContext} from "../../../App";
import ApiRoutes from "../../../util/ApiRoutes";
import usePageTitle from "../../../util/UsePageTitle";
import {userHasPermission} from "../../../util/Tools";
import {connectLevelToName} from "../../../util/ConnectLevels";
import MonitorsService from "../../../services/MonitorsService";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import LoadingSpinner from "../../misc/LoadingSpinner";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import PageActions, {PageAction} from "../../shared/PageActions";
import AppliedFilterList from "../../shared/filtering/AppliedFilterList";
import reconstructFromNodeData from "../../shared/filtering/FilterReconstructor";
import {Presets} from "../../shared/timerange/TimeRange";
import {inTimeRange} from "../../dot11/disco/signal/DiscoSignalLinks";
import MonitorType, {monitorTypeIsKnown} from "../shared/MonitorType";
import {MonitorAlertingState} from "../shared/MonitorState";
import MonitorNeedsNewerVersion from "../shared/MonitorNeedsNewerVersion";
import monitorTypeToFilterFields from "../shared/MonitorFilterFields";
import {monitorDefinitionSearchLink} from "../shared/MonitorReplay";
import requiredUserPermissionForMonitorWriteAccess from "../shared/MonitorUserPermission";
import {CONNECT_MONITORS_HELP_LINKS, MonitorBreadcrumbs, monitorsIndexRoute} from "../shared/MonitorNavigation";
import {monitorSourceToName} from "../shared/MonitorSource";
import {minutes, notFound, refusalMessage} from "../shared/MonitorFormat";

const monitorsService = new MonitorsService();

const HELP_LINK = CONNECT_MONITORS_HELP_LINKS.MONITORS;

export default function ConnectMonitorDefinitionPage() {

  const {id} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);

  const [definition, setDefinition] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [matches, setMatches] = useState(null);
  const [matchesFailed, setMatchesFailed] = useState(false);
  const [enabling, setEnabling] = useState(false);
  const [enabledMonitor, setEnabledMonitor] = useState(null);
  const [revision, setRevision] = useState(new Date());

  usePageTitle(definition ? `Monitor: ${definition.name}` : "Monitor Details");

  const type = definition ? definition.type : null;
  const canManage = !!type && userHasPermission(user, requiredUserPermissionForMonitorWriteAccess(type));
  const needsNewerVersion = !!definition && definition.needs_newer_version;
  const countsMatches = canManage && !definition.monitor_uuid && !needsNewerVersion;

  useEffect(() => setDefinition(null), [id, organizationId, tenantId]);

  useEffect(() => {
    const request = new AbortController();

    setLoadError(null);
    monitorsService.findConnectDefinition(id, organizationId, tenantId, setDefinition, (error) => {
      if (notFound(error)) {
        setDefinition(null);
      }

      setLoadError(error);
    }, request.signal);

    return () => request.abort();
  }, [id, organizationId, tenantId, revision]);

  useEffect(() => {
    if (!countsMatches) {
      return undefined;
    }

    const request = new AbortController();

    setMatches(null);
    setMatchesFailed(false);
    monitorsService.countConnectDefinitionMatches(id, organizationId, tenantId, setMatches,
      () => setMatchesFailed(true), request.signal);

    return () => request.abort();
  }, [id, organizationId, tenantId, countsMatches, revision]);

  const onEnable = (e) => {
    e.preventDefault();

    if (enabling) {
      return;
    }

    setEnabling(true);
    monitorsService.enableConnectDefinition(id, organizationId, tenantId, (response) => {
      toast.success("Monitor enabled.");
      setEnabledMonitor(response.data.uuid);
    }, (error) => {
      toast.error(notFound(error) ? "Nzyme Connect does not provide this monitor."
        : refusalMessage(error, "The monitor could not be enabled."));
      setEnabling(false);
      setRevision(new Date());
    });
  }

  if (loadError && !definition) {
    return (
      <div className="alert alert-warning">
        {notFound(loadError) ? "Nzyme Connect does not provide this monitor." : "The monitor could not be loaded."}
      </div>
    )
  }

  if (!definition) {
    return <LoadingSpinner />
  }

  const monitorUuid = enabledMonitor || definition.monitor_uuid;
  if (monitorUuid) {
    return <Navigate replace to={ApiRoutes.ALERTS.MONITORS.DETAILS(monitorUuid)} />
  }

  const filters = needsNewerVersion ? null
    : reconstructFromNodeData(JSON.parse(definition.filters), monitorTypeToFilterFields(type));
  const matchesLink = needsNewerVersion ? null
    : inTimeRange(monitorDefinitionSearchLink(definition), Presets.RELATIVE_HOURS_24);

  const matchCount = () => {
    if (matchesFailed) {
      return <span className="text-muted">The matches could not be counted.</span>
    }

    if (!matches) {
      return <i className="fa-solid fa-circle-notch fa-spin"></i>
    }

    return numeral(matches.matches).format("0,0");
  }

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-12">
          <MonitorBreadcrumbs type={type}>
            <li className="breadcrumb-item active text-break" aria-current="page">{definition.name}</li>
          </MonitorBreadcrumbs>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-8">
          <h1 className="text-break">
            <i className="fa-solid fa-circle text-muted"
               title={needsNewerVersion ? "Monitor needs a newer version of Nzyme." : "Monitor is not enabled."}></i>{" "}
            Monitor &quot;{definition.name}&quot;
          </h1>
        </div>

        <div className="col-4 text-end">
          <PageActions back={monitorsIndexRoute(type)} help={HELP_LINK}>
            {canManage && !needsNewerVersion ?
              <PageAction onClick={onEnable} disabled={enabling}>Enable Monitor</PageAction> : null}
            {needsNewerVersion ? null : <PageAction to={matchesLink}>Show Matches</PageAction>}
          </PageActions>
        </div>
      </div>

      {needsNewerVersion ?
        <div className="row mt-3">
          <div className="col-12">
            <MonitorNeedsNewerVersion enabledBefore={false} />
          </div>
        </div> : null}

      <div className="row mt-3">
        <div className="col-xl-12 col-xxl-6">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Details"
                                     helpLink={HELP_LINK}
                                     refreshAction={() => setRevision(new Date())} />

              <dl className="mb-0">
                <dt>Type</dt>
                <dd>
                  {monitorTypeIsKnown(type) ? <span className="text-bold"><MonitorType type={type} /></span>
                    : <span className="text-muted">Unknown</span>}
                </dd>
                <dt>Source</dt>
                <dd>{monitorSourceToName("CONNECT")}</dd>
                {definition.level ?
                  <React.Fragment>
                    <dt>Level</dt>
                    <dd>{connectLevelToName(definition.level)}</dd>
                  </React.Fragment> : null}
                <dt>Category</dt>
                <dd className="text-break">
                  {definition.category ? definition.category : <span className="text-muted">None</span>}
                </dd>
                <dt>Description</dt>
                <dd>
                  {definition.description ?
                    <span className="text-break" style={{whiteSpace: "pre-wrap"}}>{definition.description}</span>
                    : <span className="text-muted">No description.</span>}
                </dd>
                {definition.guidance ?
                  <React.Fragment>
                    <dt>Guidance</dt>
                    <dd><span className="text-break" style={{whiteSpace: "pre-wrap"}}>{definition.guidance}</span></dd>
                  </React.Fragment> : null}
                <dt>Enabled</dt>
                <dd className="mb-0">No</dd>
              </dl>
            </div>
          </div>
        </div>

        <div className="col-xl-12 col-xxl-6 mt-3 mt-xxl-0">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Default Trigger" helpLink={HELP_LINK} />

              <dl className="mb-0">
                <dt>Trigger Condition</dt>
                <dd>
                  More than {numeral(definition.trigger_condition).format("0,0")}{" "}
                  {definition.trigger_condition === 1 ? "result" : "results"}
                </dd>
                <dt>Interval</dt>
                <dd>{minutes(definition.interval)}</dd>
                <dt>Lookback</dt>
                <dd>{minutes(definition.lookback)}</dd>
                <dt>Alerting</dt>
                <dd className="mb-0"><MonitorAlertingState enabled={definition.alerting_enabled} /></dd>
              </dl>

              <p className="text-muted mt-3 mb-0">
                An enabled monitor uses these values until they are changed on the monitor.
              </p>
            </div>
          </div>

          {canManage && !needsNewerVersion ?
            <div className="card mt-3">
              <div className="card-body">
                <CardTitleWithControls title="Matches"
                                       helpLink={HELP_LINK}
                                       fixedAppliedTimeRange={Presets.RELATIVE_HOURS_24}
                                       refreshAction={() => setRevision(new Date())} />

                <dl className="mb-0">
                  <dt>Matches of the Filters</dt>
                  <dd className="mb-0">{matchCount()}</dd>
                </dl>

                <p className="text-muted mt-3 mb-0">
                  The matches are counted at the taps you can access. <Link to={matchesLink}>Show Matches</Link>
                </p>
              </div>
            </div> : null}
        </div>
      </div>

      {needsNewerVersion ? null :
        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Filters" helpLink={HELP_LINK} />

                <AppliedFilterList filters={filters} hideHeadline={true} />
              </div>
            </div>
          </div>
        </div>}
    </React.Fragment>
  )

}
