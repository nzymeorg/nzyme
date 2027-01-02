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
import reconstructFromNodeData from "../../shared/filtering/FilterReconstructor";
import monitorTypeToFilterFields from "../shared/MonitorFilterFields";
import {CONNECT_MONITORS_HELP_LINKS, MonitorBreadcrumbs} from "../shared/MonitorNavigation";
import MonitorExclusionForm from "./MonitorExclusionForm";

const monitorsService = new MonitorsService();

export default function EditMonitorExclusionPage() {

  const {id, uuid} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();

  const [monitor, setMonitor] = useState(null);
  const [exclusion, setExclusion] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [redirect, setRedirect] = useState(false);

  usePageTitle(exclusion ? `Edit Monitor Exclusion: ${exclusion.name}` : "Edit Monitor Exclusion");

  useEffect(() => {
    const request = new AbortController();

    setMonitor(null);
    setExclusion(null);
    setLoadError(null);
    monitorsService.findOne(id, organizationId, tenantId, setMonitor, setLoadError, request.signal);
    monitorsService.findExclusion(id, uuid, setExclusion, setLoadError, request.signal);

    return () => request.abort();
  }, [id, uuid, organizationId, tenantId]);

  const save = (payload, onError) => {
    monitorsService.updateExclusion(id, uuid, payload, () => {
      toast.success("Exclusion updated.");
      setRedirect(true);
    }, onError);
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.ALERTS.MONITORS.EXCLUSIONS.DETAILS(id, uuid)} />
  }

  if (loadError) {
    return (
      <div className="alert alert-warning">
        {loadError.response && loadError.response.status === 404
          ? "Exclusion not found." : "The exclusion could not be loaded."}{" "}
        <Link to={ApiRoutes.ALERTS.MONITORS.DETAILS(id)}>Back to Monitor</Link>
      </div>
    )
  }

  if (!monitor || !exclusion) {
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
            <li className="breadcrumb-item text-break">
              <Link to={ApiRoutes.ALERTS.MONITORS.EXCLUSIONS.DETAILS(monitor.uuid, exclusion.uuid)}>
                {exclusion.name}
              </Link>
            </li>
            <li className="breadcrumb-item active" aria-current="page">Edit</li>
          </MonitorBreadcrumbs>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-8">
          <h1 className="text-break">Edit Monitor Exclusion &quot;{exclusion.name}&quot;</h1>
        </div>

        <div className="col-4 text-end">
          <PageActions back={ApiRoutes.ALERTS.MONITORS.EXCLUSIONS.DETAILS(monitor.uuid, exclusion.uuid)}
                       help={CONNECT_MONITORS_HELP_LINKS.EXCLUSIONS} />
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-xl-12 col-xxl-8">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Edit Exclusion" helpLink={CONNECT_MONITORS_HELP_LINKS.EXCLUSIONS} />

              <MonitorExclusionForm monitor={monitor}
                                    initialValues={{
                                      name: exclusion.name,
                                      description: exclusion.description ? exclusion.description : "",
                                      enabled: exclusion.enabled,
                                      filters: reconstructFromNodeData(
                                        JSON.parse(exclusion.filters), monitorTypeToFilterFields(monitor.type)
                                      )
                                    }}
                                    submitText="Save Exclusion"
                                    onSubmit={save} />
            </div>
          </div>
        </div>
      </div>
    </React.Fragment>
  )

}
