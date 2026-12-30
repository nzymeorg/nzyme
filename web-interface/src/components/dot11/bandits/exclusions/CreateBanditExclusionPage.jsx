import React, {useEffect, useState} from "react";
import {Link, Navigate, useLocation} from "react-router-dom";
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

const nameOf = (bandit, bssid, deviceId) => {
  if (deviceId) {
    return (bandit ? bandit.name + " device " : "Device ") + deviceId.substring(0, 12);
  }

  if (bandit && bssid) {
    return bandit.name + " at " + bssid;
  }

  if (bandit) {
    return bandit.name;
  }

  return bssid ? "BSSID " + bssid : "";
}

export default function CreateBanditExclusionPage() {

  usePageTitle("Create Bandit Exclusion");

  const [organizationId, tenantId] = useSelectedTenant();
  const query = new URLSearchParams(useLocation().search);

  const banditSource = query.get("bandit_source");
  const banditId = query.get("bandit_id");

  const [bandit, setBandit] = useState(null);
  const [banditResolved, setBanditResolved] = useState(!banditSource || !banditId);
  const [created, setCreated] = useState(null);

  useEffect(() => {
    if (!banditSource || !banditId) {
      return undefined;
    }

    const request = new AbortController();
    const found = (definition) => {
      setBandit({source: definition.source, id: definition.id, name: definition.name});
      setBanditResolved(true);
    }
    const notFound = () => setBanditResolved(true);

    if (banditSource === "CUSTOM") {
      dot11Service.findCustomBandit(banditId, found, notFound, request.signal);
    } else {
      dot11Service.findConnectBandit(banditId, organizationId, tenantId, found, notFound, request.signal);
    }

    return () => request.abort();
  }, [banditSource, banditId, organizationId, tenantId]);

  const create = (payload, onError) => {
    dot11Service.createBanditExclusion(organizationId, tenantId, payload, (response) => {
      toast.success("Exclusion created.");
      setCreated(response.data);
    }, onError);
  }

  if (created) {
    return <Navigate to={created.uuid ? ApiRoutes.DOT11.BANDITS.EXCLUSIONS.DETAILS(created.uuid)
        : ApiRoutes.DOT11.BANDITS.EXCLUSIONS.INDEX} />
  }

  const bssid = query.get("bssid") || "";
  const deviceId = query.get("device_id") || "";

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
            <PageActions back={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.INDEX} help={BANDITS_HELP_LINKS.EXCLUSIONS} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-8">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Exclusion" helpLink={BANDITS_HELP_LINKS.EXCLUSIONS} />

                {banditResolved ?
                    <React.Fragment>
                      {banditId && !bandit ?
                          <div className="alert alert-warning">
                            The bandit this exclusion was meant for no longer exists.
                          </div> : null}

                      <BanditExclusionForm organizationId={organizationId}
                                           tenantId={tenantId}
                                           initialValues={{
                                             name: nameOf(bandit, bssid, deviceId).substring(0, 128),
                                             bandit: bandit,
                                             bssid: bssid,
                                             ssid: query.get("ssid") || "",
                                             fingerprint: query.get("fingerprint") || "",
                                             device_id: deviceId
                                           }}
                                           submitText="Create Exclusion"
                                           onSubmit={create} />
                    </React.Fragment>
                    : <LoadingSpinner />}
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
