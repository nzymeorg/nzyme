import React, {useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import {toast} from "react-toastify";
import ApiRoutes from "../../../../../util/ApiRoutes";
import usePageTitle from "../../../../../util/UsePageTitle";
import useSelectedTenant from "../../../../system/tenantselector/useSelectedTenant";
import LoadingSpinner from "../../../../misc/LoadingSpinner";
import PageActions from "../../../../shared/PageActions";
import Dot11Service from "../../../../../services/Dot11Service";
import {DEVICE_DEFINITIONS_HELP_LINKS} from "../DeviceDefinitionLinks";
import DeviceExclusionForm from "./DeviceExclusionForm";

const dot11Service = new Dot11Service();

export default function EditDeviceExclusionPage() {

  usePageTitle("Edit Device Definition Exclusion");

  const {uuid} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();

  const [exclusion, setExclusion] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [redirect, setRedirect] = useState(false);

  useEffect(() => {
    const request = new AbortController();

    setExclusion(null);
    setLoadError(null);
    dot11Service.findDeviceExclusion(uuid, organizationId, tenantId, setExclusion, setLoadError, request.signal);

    return () => request.abort();
  }, [uuid, organizationId, tenantId]);

  const save = (payload, onError) => {
    dot11Service.updateDeviceExclusion(uuid, organizationId, tenantId, payload, () => {
      toast.success("Exclusion updated.");
      setRedirect(true);
    }, onError);
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.EXCLUSIONS.DETAILS(uuid)} />
  }

  if (loadError) {
    return (
        <div className="alert alert-warning">
          {loadError.response && loadError.response.status === 404
              ? "Exclusion not found." : "The exclusion could not be loaded."}{" "}
          <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS}>Back to Settings</Link>
        </div>
    )
  }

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
                  <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS}>Settings</Link>
                </li>
                {exclusion ?
                    <li className="breadcrumb-item text-break">
                      <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.EXCLUSIONS.DETAILS(exclusion.uuid)}>
                        {exclusion.name}
                      </Link>
                    </li> : null}
                <li className="breadcrumb-item active" aria-current="page">Edit</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-8">
            <h1 className="text-break">
              Edit Device Definition Exclusion {exclusion ? <span>&quot;{exclusion.name}&quot;</span> : null}
            </h1>
          </div>

          <div className="col-4 text-end">
            <PageActions back={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.EXCLUSIONS.DETAILS(uuid)}
                         help={DEVICE_DEFINITIONS_HELP_LINKS.EXCLUSIONS} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-8">
            <div className="card">
              <div className="card-body">
                {exclusion ?
                    <DeviceExclusionForm organizationId={organizationId}
                                         tenantId={tenantId}
                                         initialValues={{
                                           name: exclusion.name,
                                           description: exclusion.description ? exclusion.description : "",
                                           enabled: exclusion.enabled,
                                           definition: exclusion.definition_id
                                               ? {id: exclusion.definition_id, name: exclusion.definition_name}
                                               : null,
                                           bssid: exclusion.bssid ? exclusion.bssid.mac.address : ""
                                         }}
                                         editedUuid={exclusion.uuid}
                                         submitText="Save Exclusion"
                                         onSubmit={save} />
                    : <LoadingSpinner />}
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
