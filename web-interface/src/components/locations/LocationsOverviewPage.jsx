import React from "react";
import usePageTitle from "../../util/UsePageTitle";
import LocationsTable from "./LocationsTable";
import CardTitleWithControls from "../shared/CardTitleWithControls";
import WithPermission from "../misc/WithPermission";
import ApiRoutes from "../../util/ApiRoutes";
import {Link} from "react-router-dom";

export default function LocationsOverviewPage() {

  usePageTitle("Locations");

  return (
    <>
      <div className="row">
        <div className="col-12">
          <h1>Locations</h1>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="All Locations"
                                     helpLink="https://go.nzyme.org/locations"
                                     slim={true} />

              <LocationsTable />

              <WithPermission permission="locations_manage">
                <Link className="btn btn-sm btn-secondary mt-3" to={ApiRoutes.LOCATIONS.CREATE}>Create Location</Link>
              </WithPermission>
            </div>
          </div>
        </div>
      </div>
    </>
  )

}