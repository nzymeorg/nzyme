import React, {useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import {toast} from "react-toastify";
import ApiRoutes from "../../../util/ApiRoutes";
import usePageTitle from "../../../util/UsePageTitle";
import MonitorsService from "../../../services/MonitorsService";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import LoadingSpinner from "../../misc/LoadingSpinner";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import PageActions from "../../shared/PageActions";
import {CONNECT_MONITORS_HELP_LINKS, MonitorBreadcrumbs} from "../shared/MonitorNavigation";
import {notFound} from "../shared/MonitorFormat";
import MonitorExclusionForm from "./MonitorExclusionForm";

const monitorsService = new MonitorsService();

export default function CreateMonitorExclusionPage() {

  const {id} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();

  const [monitor, setMonitor] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [created, setCreated] = useState(null);

  usePageTitle("Create Monitor Exclusion");

  useEffect(() => {
    const request = new AbortController();

    setMonitor(null);
    setLoadError(null);
    monitorsService.findOne(id, organizationId, tenantId, setMonitor, setLoadError, request.signal);

    return () => request.abort();
  }, [id, organizationId, tenantId]);

  const save = (payload, onError) => {
    monitorsService.createExclusion(id, payload, (response) => {
      toast.success("Exclusion created.");
      setCreated(response.data.uuid);
    }, onError);
  }

  if (created) {
    return <Navigate to={ApiRoutes.ALERTS.MONITORS.EXCLUSIONS.DETAILS(id, created)} />
  }

  if (loadError) {
    return (
      <div className="alert alert-warning">
        {notFound(loadError) ? "Monitor not found." : "The monitor could not be loaded."}
      </div>
    )
  }

  if (!monitor) {
    return <LoadingSpinner />
  }

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-12">
          <MonitorBreadcrumbs type={monitor.type}>
            <li className="breadcrumb-item text-break">
              <Link to={ApiRoutes.ALERTS.MONITORS.DETAILS(monitor.uuid)}>{monitor.name}</Link>
            </li>
            <li className="breadcrumb-item">Exclusions</li>
            <li className="breadcrumb-item active" aria-current="page">Create</li>
          </MonitorBreadcrumbs>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-8">
          <h1 className="text-break">Create Exclusion of Monitor &quot;{monitor.name}&quot;</h1>
        </div>

        <div className="col-4 text-end">
          <PageActions back={ApiRoutes.ALERTS.MONITORS.DETAILS(monitor.uuid)}
                       help={CONNECT_MONITORS_HELP_LINKS.EXCLUSIONS} />
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-xl-12 col-xxl-8">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Create Exclusion" helpLink={CONNECT_MONITORS_HELP_LINKS.EXCLUSIONS} />

              <MonitorExclusionForm monitor={monitor}
                                    withEnabled={true}
                                    submitText="Create Exclusion"
                                    onSubmit={save} />
            </div>
          </div>
        </div>
      </div>
    </React.Fragment>
  )

}
