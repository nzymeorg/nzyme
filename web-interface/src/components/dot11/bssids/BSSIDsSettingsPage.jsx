import React, {useContext, useEffect, useRef, useState} from "react";
import {Link} from "react-router-dom";
import {UserContext} from "../../../App";
import {filtersApplied, userHasPermission} from "../../../util/Tools";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import SectionMenuBar from "../../shared/SectionMenuBar";
import ApiRoutes from "../../../util/ApiRoutes";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import Filters from "../../shared/filtering/Filters";
import useUrlFilters from "../../shared/filtering/useUrlFilters";
import ConfigurationSectionTable from "../../configuration/ConfigurationSectionTable";
import Dot11Service from "../../../services/Dot11Service";
import usePageTitle from "../../../util/UsePageTitle";
import {BSSIDS_MENU_ITEMS} from "./BSSIDsMenuItems";
import AdvertisementExclusionsTable from "./anomalies/exclusions/AdvertisementExclusionsTable";
import {ADVERTISEMENT_EXCLUSIONS_FILTER_FIELDS} from "./anomalies/exclusions/AdvertisementExclusionsFilterFields";

const dot11Service = new Dot11Service();

const SETTINGS_HELP_LINK = "https://go.nzyme.org/wifi-advertisement-anomalies-settings";

export default function BSSIDsSettingsPage() {

  usePageTitle("WiFi BSSID Settings");

  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);

  const [configurationFailed, setConfigurationFailed] = useState(false);
  const configurationRequest = useRef(null);

  const [filters, setFilters] = useUrlFilters(ADVERTISEMENT_EXCLUSIONS_FILTER_FIELDS);
  const [orderColumn, setOrderColumn] = useState("name");
  const [orderDirection, setOrderDirection] = useState("ASC");

  const [exclusions, setExclusions] = useState(null);
  const [exclusionsPage, setExclusionsPage] = useState(1);
  const [revision, setRevision] = useState(new Date());

  const perPage = 25;

  const applyFilters = (newFilters) => {
    setExclusionsPage(1);
    setFilters(newFilters);
  }

  const applyOrderColumn = (column) => {
    setExclusionsPage(1);
    setOrderColumn(column);
  }

  const applyOrderDirection = (direction) => {
    setExclusionsPage(1);
    setOrderDirection(direction);
  }

  useEffect(() => {
    let active = true;

    setExclusions(null);
    dot11Service.findAdvertisementExclusions(organizationId, tenantId, filters, orderColumn, orderDirection, perPage,
        (exclusionsPage - 1) * perPage, (response) => active && setExclusions(response));

    return () => {
      active = false;
    }
  }, [organizationId, tenantId, filters, orderColumn, orderDirection, exclusionsPage, revision]);

  useEffect(() => {
    setConfigurationFailed(false);

    return () => {
      if (configurationRequest.current) {
        configurationRequest.current.controller.abort();
        configurationRequest.current = null;
      }
    }
  }, [organizationId, tenantId]);

  // Both configuration cards show one response. The card that asks while a request is running waits for its answer.
  const getConfiguration = (organization, tenant, setConfiguration) => {
    if (!configurationRequest.current) {
      const request = {controller: new AbortController(), waiting: []};
      const finished = () => {
        if (configurationRequest.current === request) {
          configurationRequest.current = null;
        }
      }

      configurationRequest.current = request;
      dot11Service.getAdvertisementDetectionConfiguration(organization, tenant, (configuration) => {
        finished();
        request.waiting.forEach((set) => set(configuration));
      }, () => {
        finished();
        setConfigurationFailed(true);
      }, request.controller.signal);
    }

    configurationRequest.current.waiting.push(setConfiguration);
  }

  const configuration = (section) => {
    if (configurationFailed) {
      return <div className="alert alert-warning mb-0">The settings could not be loaded.</div>
    }

    return <ConfigurationSectionTable organizationId={organizationId}
                                      tenantId={tenantId}
                                      section={section}
                                      getConfiguration={getConfiguration}
                                      updateConfiguration={dot11Service.updateAdvertisementDetectionConfiguration} />
  }

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <SectionMenuBar items={BSSIDS_MENU_ITEMS} activeRoute={ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Detections" helpLink={SETTINGS_HELP_LINK} />

                <p className="text-muted mb-2">
                  These detections look at the SSIDs that BSSIDs advertise in beacons and probe responses.
                </p>

                {configuration("detections")}
              </div>
            </div>
          </div>

          <div className="col-xl-12 col-xxl-6 mt-3 mt-xxl-0">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Alerts" helpLink={SETTINGS_HELP_LINK} />

                <p className="text-muted mb-2">
                  An alert is raised for every BSSID and location that an anomaly is recorded for. A beacon
                  swarm raises one alert per location.
                </p>

                {configuration("alerts")}
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Exclusion Filters" />

                <Filters filters={filters}
                         setFilters={applyFilters}
                         fields={ADVERTISEMENT_EXCLUSIONS_FILTER_FIELDS}
                         onMonitorsReady={() => {}} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Exclusions"
                                       helpLink="https://go.nzyme.org/wifi-advertisement-anomalies-exclusions"
                                       refreshAction={() => setRevision(new Date())} />

                <p className="text-muted">
                  An exclusion keeps a detection from recording what is known and expected.
                </p>

                {userHasPermission(user, "dot11_monitoring_manage") ?
                    <p>
                      <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.EXCLUSIONS.CREATE} className="btn btn-sm btn-primary">
                        Create Exclusion
                      </Link>
                    </p> : null}

                <AdvertisementExclusionsTable exclusions={exclusions}
                                              page={exclusionsPage}
                                              setPage={setExclusionsPage}
                                              perPage={perPage}
                                              orderColumn={orderColumn}
                                              setOrderColumn={applyOrderColumn}
                                              orderDirection={orderDirection}
                                              setOrderDirection={applyOrderDirection}
                                              filterFields={ADVERTISEMENT_EXCLUSIONS_FILTER_FIELDS}
                                              setFilters={applyFilters}
                                              filtered={filtersApplied(filters)} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
