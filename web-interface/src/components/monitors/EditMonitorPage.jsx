import React, {useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import useSelectedTenant from "../system/tenantselector/useSelectedTenant";
import usePageTitle from "../../util/UsePageTitle";
import ApiRoutes from "../../util/ApiRoutes";
import LoadingSpinner from "../misc/LoadingSpinner";
import CardTitleWithControls from "../shared/CardTitleWithControls";
import PageActions from "../shared/PageActions";
import MonitorsService from "../../services/MonitorsService";
import TapsService from "../../services/TapsService";
import MonitorTapsTable from "./shared/MonitorTapsTable";
import AppliedFilterList from "../shared/filtering/AppliedFilterList";
import reconstructFromNodeData from "../shared/filtering/FilterReconstructor";
import {onNumberInputKeyDown} from "../../util/Tools";
import monitorTypeToFilterFields from "./shared/MonitorFilterFields";
import {toast} from "react-toastify";
import {MonitorBreadcrumbs} from "./shared/MonitorNavigation";
import {connectDefaults, MAX_MONITOR_MINUTES, minutes, notFound, refusalMessage} from "./shared/MonitorFormat";
import LocationSelector from "../shared/locations/LocationSelector";
import numeral from "numeral";
import MonitorAlertingField from "./shared/MonitorAlertingField";
import MonitorNeedsNewerVersion from "./shared/MonitorNeedsNewerVersion";

const monitorsService = new MonitorsService();
const tapsService = new TapsService();

export default function EditMonitorPage() {

  const {id} = useParams();

  const [organizationId, tenantId] = useSelectedTenant();

  const [monitor, setMonitor] = useState(null);
  const [loadError, setLoadError] = useState(null);

  const [availableTaps, setAvailableTaps] = useState(null);
  const [tapsFailed, setTapsFailed] = useState(false);

  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [locationId, setLocationId] = useState("");
  const [triggerCondition, setTriggerCondition] = useState(0);
  const [interval, setInterval] = useState(1);
  const [lookback, setLookback] = useState(1);
  const [alertingEnabled, setAlertingEnabled] = useState(true);
  const [taps, setTaps] = useState(null);

  const [isSubmitting, setIsSubmitting] = useState(false);

  const [redirect, setRedirect] = useState(false);

  usePageTitle(monitor ? `Edit Monitor: ${monitor.name}` : "Monitor Details");

  useEffect(() => {
    const request = new AbortController();

    setMonitor(null);
    setLoadError(null);
    monitorsService.findOne(id, organizationId, tenantId, setMonitor, setLoadError, request.signal);

    return () => request.abort();
  }, [id, organizationId, tenantId])

  useEffect(() => {
    const request = new AbortController();

    setTapsFailed(false);
    tapsService.findAllTapsHighLevel(organizationId, tenantId, (r) => setAvailableTaps(r.data.taps),
      () => setTapsFailed(true), request.signal);

    return () => request.abort();
  }, [organizationId, tenantId]);

  useEffect(() => {
    if (monitor) {
      setName(monitor.name);
      setDescription(monitor.description ? monitor.description : "");
      setLocationId(monitor.location_id ? monitor.location_id : "");
      setTriggerCondition(monitor.trigger_condition);
      setInterval(monitor.interval);
      setLookback(monitor.lookback);
      setAlertingEnabled(monitor.alerting_enabled);
      setTaps(monitor.taps);
    }
  }, [monitor]);

  const fromConnect = !!monitor && monitor.source === "CONNECT";

  const formReady = () => {
    return name && name.trim().length > 0 && triggerCondition >= 0 && interval > 0
      && (!fromConnect || (interval <= MAX_MONITOR_MINUTES && lookback <= MAX_MONITOR_MINUTES))
  }

  const onSubmit = (e) => {
    e.preventDefault();
    setIsSubmitting(true);

    monitorsService.updateMonitorMetadata(monitor.uuid, name, description, locationId, triggerCondition, interval, lookback, alertingEnabled, () => {
      toast.success("Monitor updated.")
      setRedirect(true);
    }, (error) => {
      toast.error(refusalMessage(error, "Could not update monitor."))
      setIsSubmitting(false);
    })
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.ALERTS.MONITORS.DETAILS(monitor.uuid)} />
  }

  if (loadError && !monitor) {
    return (
      <div className="alert alert-warning">
        {notFound(loadError) ? "Monitor not found." : "The monitor could not be loaded."}
      </div>
    )
  }

  if (!monitor || (availableTaps === null && !tapsFailed)) {
    return <LoadingSpinner />;
  }

  const defaults = connectDefaults(monitor);

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-7">
          <MonitorBreadcrumbs type={monitor.type}>
            <li className="breadcrumb-item text-break">
              <Link to={ApiRoutes.ALERTS.MONITORS.DETAILS(monitor.uuid)}>{monitor.name}</Link>
            </li>
            <li className="breadcrumb-item active">Edit</li>
          </MonitorBreadcrumbs>
        </div>

        <div className="col-md-5">
            <span className="float-end">
              <PageActions back={ApiRoutes.ALERTS.MONITORS.DETAILS(monitor.uuid)} />
            </span>
        </div>
      </div>

      <div className="row">
        <div className="col-md-12">
          <h1 className="text-break">
            Edit Monitor &quot;{monitor.name}&quot;
          </h1>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-xl-12 col-xxl-6">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Edit Monitor" />

              {fromConnect ?
                <p className="text-muted">
                  Nzyme Connect provides name, description and filters of this monitor.
                </p> : null}

              {monitor.connect && monitor.connect.needs_newer_version ?
                <div className="mb-3">
                  <MonitorNeedsNewerVersion enabledBefore={true} />
                </div> : null}

              {fromConnect ? null : <div className="mb-3">
                <label htmlFor="monitor-name" className="form-label">Name</label>
                <input type="text"
                       className="form-control"
                       id="monitor-rule-name"
                       value={name}
                       onChange={e => setName(e.target.value)} />
                <div className="form-text">
                  The name of this monitor. Give it a name that helps to quickly identify what it is supposed to
                  alert on.
                </div>
              </div>}

              {fromConnect ? null : <div className="mb-3">
                <label htmlFor="monitor-description" className="form-label">Description <small>Optional</small></label>
                <textarea className="form-control"
                          id="description"
                          value={description}
                          onChange={e => setDescription(e.target.value)} />
                <div className="form-text">An optional description that provides more detail.</div>
              </div>}

              <div className="mb-3">
                <LocationSelector location={locationId}
                                  onLocationSelected={setLocationId}
                                  organizationId={monitor.organization_id}
                                  tenantId={monitor.tenant_id}
                                  hideWithoutLocations={true}
                                  helpText="The alerts of this monitor are raised at this location." />
              </div>

              <h3 className="mt-4 mb-2">Taps</h3>

              {availableTaps === null ? <div className="alert alert-warning mb-0">The taps could not be loaded.</div>
                : <MonitorTapsTable allTaps={availableTaps}
                                    selectedTaps={monitor.taps}
                                    updateTaps={taps} />}

              <h3 className="mt-4 mb-2">Filters</h3>

              <AppliedFilterList
                filters={reconstructFromNodeData(JSON.parse(monitor.filters), monitorTypeToFilterFields(monitor.type))}
                hideHeadline={true} />

              <div className="alert alert-info mt-3">
                {fromConnect ?
                  <span>
                    <strong>To change taps,</strong> apply this monitor as a search, select the taps, then overwrite
                    the taps of the monitor to save.
                  </span>
                  : <span>
                    <strong>To change taps or filters,</strong> apply this monitor as a search, make your changes,
                    then overwrite the monitor to save.
                  </span>}
              </div>

              <h3 className="mt-4 mb-2">Trigger</h3>

              <div className="mb-3">
                <label htmlFor="monitor-condition" className="form-label">Trigger Condition: Result Count</label>
                <div className="input-group">
                  <input type="number"
                         min={0}
                         onKeyDown={onNumberInputKeyDown}
                         className="form-control"
                         id="monitor-condition"
                         value={triggerCondition}
                         onChange={e => setTriggerCondition(e.target.value)}/>
                  <span className="input-group-text">Results</span>
                </div>
                <div className="form-text">
                  If the number of results exceeds the configured threshold, it triggers a detection event.
                  {defaults ? " The default of Nzyme Connect is " + numeral(defaults.default_trigger_condition).format("0,0") + "." : null}
                </div>
              </div>

              <div className="mb-3">
                <label htmlFor="monitor-interval" className="form-label">Interval</label>
                <div className="input-group">
                  <input type="number"
                         min={1}
                         max={fromConnect ? MAX_MONITOR_MINUTES : undefined}
                         onKeyDown={onNumberInputKeyDown}
                         className="form-control"
                         id="monitor-interval"
                         value={interval}
                         onChange={e => setInterval(e.target.value)}/>
                  <span className="input-group-text">Minutes</span>
                </div>
                <div className="form-text">
                  How often to execute the monitor.{" "}
                  {defaults ? "The default of Nzyme Connect is " + minutes(defaults.default_interval) + "."
                    : (fromConnect ? null : "Default: Run every minute.")}
                </div>
              </div>

              <div className="mb-3">
                <label htmlFor="monitor-lookback" className="form-label">Lookback</label>
                <div className="input-group">
                  <input type="number"
                         min={1}
                         max={fromConnect ? MAX_MONITOR_MINUTES : undefined}
                         onKeyDown={onNumberInputKeyDown}
                         className="form-control"
                         id="monitor-lookback"
                         value={lookback}
                         onChange={e => setLookback(e.target.value)}/>
                  <span className="input-group-text">Minutes</span>
                </div>
                <div className="form-text">
                  Time window for each check, measured back from the current time.{" "}
                  {defaults ? "The default of Nzyme Connect is " + minutes(defaults.default_lookback) + "."
                    : (fromConnect ? null : "Default: 1 Minute.")}
                </div>

                {defaults ?
                  <div className="form-text">
                    The monitor follows the defaults of Nzyme Connect as long as all three values are the defaults.
                  </div> : null}
              </div>

              <MonitorAlertingField enabled={alertingEnabled}
                                    setEnabled={setAlertingEnabled}
                                    connectDefault={defaults && typeof defaults.default_alerting_enabled === "boolean"
                                      ? defaults.default_alerting_enabled : null} />

              <button className="btn btn-primary"
                      disabled={!formReady() || isSubmitting}
                      type="submit"
                      onClick={onSubmit}>
                { isSubmitting ? <span><i className="fa-solid fa-circle-notch fa-spin"></i> &nbsp;Updating ...</span> : "Update Monitor" }
              </button>
            </div>
          </div>
        </div>
      </div>
    </React.Fragment>
  )

}