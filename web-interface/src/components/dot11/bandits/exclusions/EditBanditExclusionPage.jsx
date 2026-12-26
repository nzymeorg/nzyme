import React, {useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import {toast} from "react-toastify";
import ApiRoutes from "../../../../util/ApiRoutes";
import usePageTitle from "../../../../util/UsePageTitle";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import PageActions from "../../../shared/PageActions";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import Dot11Service from "../../../../services/Dot11Service";
import {BANDITS_HELP_LINKS} from "../BanditLinks";
import BanditExclusionForm from "./BanditExclusionForm";

const dot11Service = new Dot11Service();

export default function EditBanditExclusionPage() {

  usePageTitle("Edit Bandit Exclusion");

  const {uuid} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();

  const [exclusion, setExclusion] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [redirect, setRedirect] = useState(false);

  useEffect(() => {
    const request = new AbortController();

    setExclusion(null);
    setLoadError(null);
    dot11Service.findBanditExclusion(uuid, organizationId, tenantId, setExclusion, setLoadError, request.signal);

    return () => request.abort();
  }, [uuid, organizationId, tenantId]);

  const save = (payload, onError) => {
    dot11Service.updateBanditExclusion(uuid, organizationId, tenantId, payload, () => {
      toast.success("Exclusion updated.");
      setRedirect(true);
    }, onError);
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.DETAILS(uuid)} />
  }

  if (loadError) {
    return (
        <div className="alert alert-warning">
          {loadError.response && loadError.response.status === 404
              ? "Exclusion not found." : "The exclusion could not be loaded."}{" "}
          <Link to={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.INDEX}>Back to Bandit Exclusions</Link>
        </div>
    )
  }

  if (!exclusion) {
    return <LoadingSpinner />
  }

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
                <li className="breadcrumb-item text-break">
                  <Link to={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.DETAILS(uuid)}>{exclusion.name}</Link>
                </li>
                <li className="breadcrumb-item active" aria-current="page">Edit</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-8">
            <h1 className="text-break">Edit Exclusion &quot;{exclusion.name}&quot;</h1>
          </div>

          <div className="col-4 text-end">
            <PageActions back={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.DETAILS(uuid)} help={BANDITS_HELP_LINKS.EXCLUSIONS} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-8">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Exclusion" helpLink={BANDITS_HELP_LINKS.EXCLUSIONS} />

                <BanditExclusionForm key={exclusion.uuid}
                                     organizationId={organizationId}
                                     tenantId={tenantId}
                                     initialValues={{
                                       name: exclusion.name,
                                       description: exclusion.description || "",
                                       enabled: exclusion.enabled,
                                       bandit: exclusion.bandit_id ? {
                                         source: exclusion.bandit_source,
                                         id: exclusion.bandit_id,
                                         name: exclusion.bandit_name
                                       } : null,
                                       bssid: exclusion.bssid ? exclusion.bssid.mac.address : "",
                                       ssid: exclusion.ssid || "",
                                       fingerprint: exclusion.fingerprint || "",
                                       device_id: exclusion.device_id || ""
                                     }}
                                     submitText="Save Changes"
                                     onSubmit={save} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
