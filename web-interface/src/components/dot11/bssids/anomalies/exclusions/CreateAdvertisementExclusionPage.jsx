import React, {useState} from "react";
import {Link, Navigate, useLocation} from "react-router-dom";
import {toast} from "react-toastify";
import ApiRoutes from "../../../../../util/ApiRoutes";
import usePageTitle from "../../../../../util/UsePageTitle";
import useSelectedTenant from "../../../../system/tenantselector/useSelectedTenant";
import PageActions from "../../../../shared/PageActions";
import Dot11Service from "../../../../../services/Dot11Service";
import {SHORT_FINGERPRINT_CHARACTERS} from "../../../fingerprints/AccessPointFingerprint";
import AdvertisementExclusionForm, {EXCLUDED_BY} from "./AdvertisementExclusionForm";

const dot11Service = new Dot11Service();

const prefill = (bssid, fingerprint) => {
  if (bssid) {
    return {name: "BSSID " + bssid, excluded_by: EXCLUDED_BY.BSSID, value: bssid};
  }

  if (fingerprint) {
    return {
      name: "Fingerprint " + fingerprint.substring(0, SHORT_FINGERPRINT_CHARACTERS),
      excluded_by: EXCLUDED_BY.FINGERPRINT,
      value: fingerprint
    };
  }

  return {};
}

export default function CreateAdvertisementExclusionPage() {

  usePageTitle("Create Advertisement Anomaly Exclusion");

  const [organizationId, tenantId] = useSelectedTenant();
  const query = new URLSearchParams(useLocation().search);

  const [created, setCreated] = useState(null);

  const create = (payload, onError) => {
    dot11Service.createAdvertisementExclusion(organizationId, tenantId, payload, (response) => {
      toast.success("Exclusion created.");
      setCreated(response.data);
    }, onError);
  }

  if (created) {
    return <Navigate to={created.uuid ? ApiRoutes.DOT11.NETWORKS.BSSIDS.EXCLUSIONS.DETAILS(created.uuid)
        : ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS} />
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
                <li className="breadcrumb-item active" aria-current="page">Create Exclusion</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-8">
            <h1>Create Exclusion</h1>
          </div>

          <div className="col-4 text-end">
            <PageActions back={ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-8">
            <div className="card">
              <div className="card-body">
                <AdvertisementExclusionForm organizationId={organizationId}
                                            tenantId={tenantId}
                                            initialValues={prefill(query.get("bssid"), query.get("fingerprint"))}
                                            submitText="Create Exclusion"
                                            onSubmit={create} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
