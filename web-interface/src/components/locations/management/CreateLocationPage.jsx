import React, {useState} from "react";
import {Link, Navigate} from "react-router-dom";
import {toast} from "react-toastify";
import {apiErrorMessage} from "../../../util/Tools";
import ApiRoutes from "../../../util/ApiRoutes";
import usePageTitle from "../../../util/UsePageTitle";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import LocationsService from "../../../services/LocationsService";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import PageActions from "../../shared/PageActions";
import LocationForm from "./LocationForm";

const locationsService = new LocationsService();

export default function CreateLocationPage() {

  usePageTitle("Create Location");

  const [organizationId, tenantId] = useSelectedTenant();
  const [redirect, setRedirect] = useState(false);

  const create = (name, description, latitude, longitude) => {
    locationsService.create(organizationId, tenantId, name, description, latitude, longitude, () => {
      toast.success("Location created.");
      setRedirect(true);
    }, (error) => {
      toast.error(apiErrorMessage(error, "Could not create location."));
    });
  };

  if (redirect) {
    return <Navigate to={ApiRoutes.LOCATIONS.INDEX} />;
  }

  return (
    <>
      <div className="row">
        <div className="col-md-9">
          <nav aria-label="breadcrumb">
            <ol className="breadcrumb">
              <li className="breadcrumb-item"><Link to={ApiRoutes.LOCATIONS.INDEX}>Locations</Link></li>
              <li className="breadcrumb-item active" aria-current="page">Create</li>
            </ol>
          </nav>
        </div>
        <div className="col-md-3">
          <span className="float-end">
            <PageActions back={ApiRoutes.LOCATIONS.INDEX} />
          </span>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-md-12">
          <h1>Create Location</h1>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-xl-12 col-xxl-6">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Create Location" helpLink="https://go.nzyme.org/locations" />

              <LocationForm submitText="Create Location" onSubmit={create} />
            </div>
          </div>
        </div>
      </div>
    </>
  );

}
