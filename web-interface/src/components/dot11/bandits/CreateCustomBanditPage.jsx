import React, {useState} from "react";
import {Link, Navigate} from "react-router-dom";
import {toast} from "react-toastify";
import Dot11Service from "../../../services/Dot11Service";
import ApiRoutes from "../../../util/ApiRoutes";
import CustomBanditForm from "./CustomBanditForm";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import usePageTitle from "../../../util/UsePageTitle";
import PageActions from "../../shared/PageActions";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import {BANDITS_HELP_LINKS} from "./BanditLinks";

const dot11Service = new Dot11Service();

export default function CreateCustomBanditPage() {

  usePageTitle("Create Custom Bandit");

  const [organizationId, tenantId] = useSelectedTenant();

  const [created, setCreated] = useState(null);

  const create = (bandit, onError) => {
    dot11Service.createCustomBandit(organizationId, tenantId, bandit, (response) => {
      toast.success("Custom bandit created.");
      setCreated(response.data);
    }, onError);
  }

  if (created) {
    return <Navigate to={created.uuid ? ApiRoutes.DOT11.BANDITS.CUSTOM_DETAILS(created.uuid)
        : ApiRoutes.DOT11.BANDITS.DEFINITIONS} />
  }

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.OVERVIEW}>WiFi</Link></li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.DOT11.BANDITS.DEFINITIONS}>Bandit Definitions</Link>
                </li>
                <li className="breadcrumb-item active" aria-current="page">Create Custom Bandit</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-8">
            <h1>Create Custom Bandit</h1>
          </div>

          <div className="col-4 text-end">
            <PageActions back={ApiRoutes.DOT11.BANDITS.DEFINITIONS} help={BANDITS_HELP_LINKS.CUSTOM} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Custom Bandit" helpLink={BANDITS_HELP_LINKS.CUSTOM} />

                <CustomBanditForm submitText="Create Custom Bandit" onSubmit={create} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
