import React, {useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import {toast} from "react-toastify";
import {apiErrorMessage} from "../../../util/Tools";
import ApiRoutes from "../../../util/ApiRoutes";
import usePageTitle from "../../../util/UsePageTitle";
import LoadingSpinner from "../../misc/LoadingSpinner";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import LocationsService from "../../../services/LocationsService";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import PageActions from "../../shared/PageActions";
import LocationForm from "./LocationForm";
import {loadFailure} from "../LocationLoadFailure";

const locationsService = new LocationsService();

export default function EditLocationPage() {

  usePageTitle("Edit Location");

  const {uuid} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();

  const [location, setLocation] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [redirect, setRedirect] = useState(false);

  useEffect(() => {
    let current = true;
    setLocation(null);
    setNotFound(false);
    locationsService.findOne(uuid, organizationId, tenantId, (l) => {
      if (current) {
        setLocation(l);
      }
    }, (error) => {
      if (current) {
        setNotFound(loadFailure(error));
      }
    });

    return () => {
      current = false;
    };
  }, [uuid, organizationId, tenantId]);

  const update = (name, description, latitude, longitude) => {
    locationsService.update(uuid, organizationId, tenantId, name, description, latitude, longitude, () => {
      toast.success("Location updated.");
      setRedirect(true);
    }, (error) => {
      toast.error(apiErrorMessage(error, "Could not update location."));
    });
  };

  if (redirect) {
    return <Navigate to={ApiRoutes.LOCATIONS.DETAILS(uuid)} />;
  }

  if (notFound) {
    return (
      <div className="alert alert-warning">
        {notFound} <Link to={ApiRoutes.LOCATIONS.INDEX}>Back to Locations</Link>
      </div>
    );
  }

  if (!location) {
    return <LoadingSpinner />;
  }

  return (
    <>
      <div className="row">
        <div className="col-md-9">
          <nav aria-label="breadcrumb">
            <ol className="breadcrumb">
              <li className="breadcrumb-item"><Link to={ApiRoutes.LOCATIONS.INDEX}>Locations</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.LOCATIONS.DETAILS(location.id)}>{location.name}</Link></li>
              <li className="breadcrumb-item active" aria-current="page">Edit</li>
            </ol>
          </nav>
        </div>
        <div className="col-md-3">
          <span className="float-end">
            <PageActions back={ApiRoutes.LOCATIONS.DETAILS(location.id)} />
          </span>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-md-12">
          <h1>Location &quot;{location.name}&quot;</h1>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-xl-12 col-xxl-6">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Edit Location" helpLink="https://go.nzyme.org/locations" />

              <LocationForm submitText="Update Location"
                            name={location.name}
                            description={location.description}
                            latitude={location.latitude}
                            longitude={location.longitude}
                            defaultMapZoomLevel={(location.latitude && location.longitude) ? 18 : 1}
                            onSubmit={update} />
            </div>
          </div>
        </div>
      </div>
    </>
  );

}
