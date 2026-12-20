import React, {useContext, useEffect, useState} from "react";
import Paginator from "../misc/Paginator";
import TapLink from "../shared/taps/TapLink";
import {floorLabel} from "./building/BuildingModel";
import usePageTitle from "../../util/UsePageTitle";
import LoadingSpinner from "../misc/LoadingSpinner";
import {Link, Navigate, useParams} from "react-router-dom";
import useSelectedTenant from "../system/tenantselector/useSelectedTenant";
import LocationsService from "../../services/LocationsService";
import ApiRoutes from "../../util/ApiRoutes";
import LocationWeatherCondition from "./shared/LocationWeatherCondition";
import CardTitleWithControls from "../shared/CardTitleWithControls";
import PageActions, {PageAction} from "../shared/PageActions";
import LocationTemperature from "./shared/LocationTemperature";
import LocationWind from "./shared/LocationWind";
import LocationVisibility from "./shared/LocationVisibility";
import LatLonMap from "../shared/LatLonMap";
import EnvironmentalAlertsList from "./EnvironmentalAlertsList";
import LatitudeLongitude from "../shared/LatitudeLongitude";
import moment from "moment";
import momentTimezone from "moment-timezone";
import Clock from "./Clock";
import WithPermission from "../misc/WithPermission";
import {UserContext} from "../../App";
import AlertsTableRow from "../alerts/AlertsTableRow";
import {alertsAtLocationLink} from "../alerts/AlertFilterFields";
import DisplaysTable from "../dashboards/displays/DisplaysTable";
import numeral from "numeral";
import * as L from "leaflet";
import {toast} from "react-toastify";
import {apiErrorMessage, userHasPermission} from "../../util/Tools";
import BuildingPreview from "./building/BuildingPreview";
import {loadFailure} from "./LocationLoadFailure";

const locationsService = new LocationsService();

const PER_PAGE = 15;

export default function LocationDetailsPage() {

  const {uuid} = useParams();

  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);

  const [location, setLocation] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [deleted, setDeleted] = useState(false);
  const [revision, setRevision] = useState(0);
  const [floorsPage, setFloorsPage] = useState(1);
  const [tapsPage, setTapsPage] = useState(1);

  const canManage = userHasPermission(user, "locations_manage");

  const [now, setNow] = useState(new Date());

  const locationIcon = L.icon({
    iconUrl: window.appConfig.assetsUri + 'static/leaflet/icon-location.png',
    iconSize: [40, 40],
    iconAnchor: [20, 20],
    tooltipAnchor: [0, -20]
  });

  usePageTitle(location ? `Location: ${location.name}` : "Location Details");

  useEffect(() => {
    const id = setInterval(() => setNow(new Date()), 1000);
    return () => clearInterval(id);
  }, []);

  useEffect(() => {
    setLocation(null);
    setNotFound(false);
    setFloorsPage(1);
    setTapsPage(1);
    locationsService.findOne(uuid, organizationId, tenantId, setLocation, (error) => setNotFound(loadFailure(error)));
  }, [uuid, organizationId, tenantId, revision]);

  const onEnvironmentalAlertEventingToggle = (e) => {
    locationsService.setEnvironmentalAlertEventing(uuid, organizationId, tenantId, e.target.checked, () => {
      toast.success("Environmental monitoring settings updated.");
      setRevision(r => r + 1);
    });
  };

  const deleteLocation = () => {
    if (!confirm("Really delete location?")) {
      return;
    }

    locationsService.delete(uuid, organizationId, tenantId, () => {
      toast.success("Location deleted.");
      setDeleted(true);
    }, (error) => {
      toast.error(apiErrorMessage(error, "Could not delete location."));
    });
  };

  if (deleted) {
    return <Navigate to={ApiRoutes.LOCATIONS.INDEX} />;
  }

  if (notFound) {
    return (
      <div className="alert alert-warning">
        {notFound} <Link to={ApiRoutes.LOCATIONS.INDEX}>Back to Locations</Link>
      </div>
    )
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
              <li className="breadcrumb-item active" aria-current="page">{location.name}</li>
            </ol>
          </nav>
        </div>
        <div className="col-md-3">
              <span className="float-end">
                <PageActions back={ApiRoutes.LOCATIONS.INDEX}>
                  {canManage ?
                    <PageAction to={ApiRoutes.LOCATIONS.EDIT(location.id)}>Edit Location</PageAction>
                    : null}
                </PageActions>
              </span>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-md-12">
          <h1>Location &quot;{location.name}&quot;</h1>
        </div>
      </div>

      { location.description ?
        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Description" slim={true}/>
                {location.description}
              </div>
            </div>
          </div>
        </div> : null }

      <div className="row mt-3">
        <div className="col-md-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Coordinates" slim={true} />

              { location.latitude && location.longitude ?
                <><LatLonMap editMode={false}
                           containerHeight={400}
                           defaultZoomLevel={10}
                             icon={locationIcon}
                           latitude={location.latitude}
                           longitude={location.longitude} />
                  <dl className="mt-3 mb-0">
                    <dt>Latitude, Longitude</dt>
                    <dd>
                      <LatitudeLongitude latitude={location.latitude}
                                         longitude={location.longitude}
                                         skipAccuracy={true} />
                    </dd>
                  </dl>
                </> : <span className="text-muted">No coordinates defined for this location.</span>}
            </div>
          </div>
        </div>
      </div>

      { location.timezone ?
        <div className="row mt-3">
          <Clock title="Local Time" timezone={location.timezone} referenceTimezone={moment.tz.guess()} now={now} />
          <Clock title="Your Time" timezone={moment.tz.guess()} referenceTimezone={moment.tz.guess()} now={now} />
        </div> : null }

      <div className="row mt-3">
        <div className="col-md-4">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Current Weather Observation"
                                     helpLink="https://go.nzyme.org/environmental-monitoring"
                                     slim={true}/>

              <dl className="mb-0 mt-2">
                <dt>Condition</dt>
                <dd><LocationWeatherCondition environment={location.environment} /></dd>
                <dt>Temperature</dt>
                <dd><LocationTemperature environment={location.environment} /></dd>
                <dt>Wind</dt>
                <dd><LocationWind environment={location.environment} /></dd>
                <dt>Visibility</dt>
                <dd><LocationVisibility environment={location.environment} /></dd>
              </dl>
            </div>
          </div>
        </div>
        <div className="col-md-8">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Environmental Alerts"
                                     helpLink="https://go.nzyme.org/environmental-monitoring"
                                     slim={true}/>

              <div style={{maxHeight: 195, overflowY: "auto"}}>
                <EnvironmentalAlertsList environment={location.environment} />
              </div>
            </div>
          </div>
        </div>
      </div>

      { location.environment && location.environment.metar ?
        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="METAR"
                                       helpLink="https://go.nzyme.org/environmental-monitoring"
                                       slim={true} />

                <div className="metar mb-0">{location.environment.metar}</div>
              </div>
            </div>
          </div>
        </div> : null }

      <div className="row mt-3">
        <div className="col-md-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Building" slim={true} helpLink="https://go.nzyme.org/locations-buildings" />

              <BuildingPreview locationId={location.id} organizationId={organizationId} tenantId={tenantId} />

              {(location.floors && location.floors.length > 0) ?
                <>
                  <table className="table table-sm table-hover table-striped mb-0">
                    <thead>
                    <tr>
                      <th>Number</th>
                      <th>Name</th>
                      <th>Floor Plan Drawn</th>
                      <th>Taps Placed on Floor</th>
                    </tr>
                    </thead>
                    <tbody>
                    {location.floors.slice((floorsPage - 1) * PER_PAGE, floorsPage * PER_PAGE).map((floor) => {
                      return (
                        <tr key={floor.uuid}>
                          <td>{floorLabel(floor)}</td>
                          <td><Link to={ApiRoutes.LOCATIONS.FLOOR(location.id, floor.uuid)}>{floor.name}</Link></td>
                          <td>
                            {floor.has_floor_plan ? <span><i className="fa-solid fa-circle-check text-success"></i> Yes</span>
                              : <span><i className="fa-solid fa-triangle-exclamation text-warning"></i> No</span>}
                          </td>
                          <td>{numeral(floor.tap_count).format()}</td>
                        </tr>
                      )
                    })}
                    </tbody>
                  </table>

                  {location.floors.length > PER_PAGE ?
                    <div className="mt-3">
                      <Paginator itemCount={location.floors.length} perPage={PER_PAGE} setPage={setFloorsPage} page={floorsPage} />
                    </div> : null}
                </>
                : <div className="alert alert-info mb-0">No floors configured for this location.</div> }

              <Link className="btn btn-sm btn-secondary mt-3" to={ApiRoutes.LOCATIONS.BUILDING(location.id)}>
                {canManage ? "Manage Building" : "Show Building"}
              </Link>
            </div>
          </div>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-md-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Taps" slim={true} />

              {(location.taps && location.taps.length > 0) ?
                <>
                  <table className="table table-sm table-hover table-striped">
                    <thead>
                    <tr>
                      <th>Tap</th>
                      <th>Online</th>
                    </tr>
                    </thead>
                    <tbody>
                    {location.taps.slice((tapsPage - 1) * PER_PAGE, tapsPage * PER_PAGE).map((tap) => {
                      return (
                        <tr key={tap.uuid}>
                          <td><TapLink uuid={tap.uuid} name={tap.name} /></td>
                          <td>
                            {tap.is_online ? <span className="text-success"><i className="fa fa-circle"></i> Online</span>
                              : <span className="text-danger"><i className="fa fa-circle"></i> Offline</span>}
                          </td>
                        </tr>
                      )
                    })}
                    </tbody>
                  </table>

                  {location.taps.length > PER_PAGE ?
                    <Paginator itemCount={location.taps.length} perPage={PER_PAGE} setPage={setTapsPage} page={tapsPage} /> : null}
                </>
                : <div className="alert alert-info mb-0">No taps present at this location.</div> }
            </div>
          </div>
        </div>
      </div>

      {user.dashboards_enabled ?
        <WithPermission permission="dashboards_manage">
          <div className="row mt-3">
            <div className="col-md-12">
              <div className="card">
                <div className="card-body">
                  <CardTitleWithControls title="Dashboard Displays" slim={true}
                                         helpLink="https://go.nzyme.org/dashboards-displays" />

                  <DisplaysTable organizationId={organizationId} tenantId={tenantId} locationId={location.id} />
                </div>
              </div>
            </div>
          </div>
        </WithPermission> : null}

      <WithPermission permission="alerts_view">
        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Detection Alerts at This Location" slim={true} />

                <p className="text-muted">
                  The table shows the 15 most recent active alerts that were raised at this
                  location. <Link to={alertsAtLocationLink(location.name)}>Show all alerts at this location</Link>
                </p>

                { (location.alerts && location.alerts.length > 0) ?
                <table className="table table-sm table-hover table-striped">
                  <thead>
                  <tr>
                    <th className="text-nowrap">Status</th>
                    <th>Details</th>
                    <th>Type</th>
                    <th>Subsystem</th>
                    <th>Affected</th>
                    <th>Re-activations</th>
                    <th>First Seen</th>
                    <th>Last Seen</th>
                    <th>Source</th>
                  </tr>
                  </thead>
                  <tbody>
                  {location.alerts.map(function(alert, i){
                    return <AlertsTableRow key={"alert-" + i}
                                           hideControls={true}
                                           hideLocation={true}
                                           alert={alert} />
                  })}
                  </tbody>
                </table> : <div className="alert alert-info mb-0">No active alerts at this location.</div> }
              </div>
            </div>
          </div>
        </div>
      </WithPermission>

      {canManage ?
        <div className="row mt-3">
          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Environmental Monitoring"
                                       slim={true}
                                       helpLink="https://go.nzyme.org/environmental-monitoring" />

                <div className="form-check form-switch mt-2">
                  <input className="form-check-input"
                         checked={location.environmental_alert_eventing_enabled}
                         onChange={onEnvironmentalAlertEventingToggle}
                         type="checkbox"
                         id="enableEnvironmentalAlertEventing"/>
                  <label className="form-check-label" htmlFor="enableEnvironmentalAlertEventing">
                    Create detection events for severe environmental alerts
                  </label>
                </div>
              </div>
            </div>
          </div>

          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Delete Location" slim={true} />

                <p>
                  A location with floors cannot be deleted.
                </p>

                <button className="btn btn-sm btn-danger" onClick={deleteLocation} disabled={location.floors.length !== 0}>
                  Delete Location
                </button>
              </div>
            </div>
          </div>
        </div> : null}

    </>

  )

}