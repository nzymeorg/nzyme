import React, {useEffect, useState} from "react";
import SectionMenuBar from "../../../shared/SectionMenuBar";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import ApiRoutes from "../../../../util/ApiRoutes";
import usePageTitle from "../../../../util/UsePageTitle";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import Filters from "../../../shared/filtering/Filters";
import useUrlFilters from "../../../shared/filtering/useUrlFilters";
import {DEVICE_DEFINITION_FILTER_FIELDS} from "./DeviceDefinitionFilterFields";
import DeviceRecognitionService from "../../../../services/ethernet/DeviceRecognitionService";
import {ASSETS_MENU_ITEMS} from "../AssetsMenuItems";
import DeviceDefinitionsUnavailableCard from "./DeviceDefinitionsUnavailableCard";
import DeviceDefinitionsStatus from "./DeviceDefinitionsStatus";
import DeviceCategoriesTable from "./DeviceCategoriesTable";
import DeviceDefinitionsCard from "./DeviceDefinitionsCard";

const deviceRecognitionService = new DeviceRecognitionService();

export default function DeviceDefinitionsPage() {

  usePageTitle("Device Definitions");

  const [organizationId, tenantId] = useSelectedTenant();
  const [filters, setFilters] = useUrlFilters(DEVICE_DEFINITION_FILTER_FIELDS);

  const [status, setStatus] = useState(null);
  // Kept while the status loads again, so that the cards below it stay where they are.
  const [available, setAvailable] = useState(null);
  const [categories, setCategories] = useState(null);
  const [revision, setRevision] = useState(new Date());

  useEffect(() => {
    let current = true;

    setStatus(null);
    deviceRecognitionService.getStatus(organizationId, tenantId, (response) => {
      if (current) {
        setStatus(response);
        setAvailable(response.available);
      }
    });

    return () => { current = false; }
  }, [organizationId, tenantId, revision]);

  useEffect(() => {
    if (!available) {
      return;
    }

    let current = true;

    setCategories(null);
    deviceRecognitionService.findAllCategories(organizationId, tenantId, (response) => {
      if (current) {
        setCategories(response);
      }
    });

    return () => { current = false; }
  }, [available, organizationId, tenantId, revision]);

  const refresh = () => setRevision(new Date());

  const content = () => {
    if (available === false) {
      return <DeviceDefinitionsUnavailableCard />
    }

    return (
      <React.Fragment>
        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Device Definitions"
                                       refreshAction={refresh}
                                       helpLink="https://go.nzyme.org/ethernet-device-recognition" />

                <DeviceDefinitionsStatus status={status} />
              </div>
            </div>
          </div>
        </div>

        {available ?
          <React.Fragment>
            <div className="row mt-3">
              <div className="col-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Categories" refreshAction={refresh} />

                    <p className="text-muted">
                      Assets are not recognized as any device of a category that is switched off.
                    </p>

                    <DeviceCategoriesTable categories={categories}
                                           setFilters={setFilters}
                                           organizationId={organizationId}
                                           tenantId={tenantId}
                                           onChanged={refresh} />
                  </div>
                </div>
              </div>
            </div>

            <div className="row mt-3">
              <div className="col-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Definition Filters"
                                           helpLink="https://go.nzyme.org/ethernet-device-recognition-definitions" />

                    <Filters filters={filters}
                             setFilters={setFilters}
                             fields={DEVICE_DEFINITION_FILTER_FIELDS}
                             onMonitorsReady={() => {}} />
                  </div>
                </div>
              </div>
            </div>

            <div className="row mt-3">
              <div className="col-12">
                <div className="card">
                  <div className="card-body">
                    <DeviceDefinitionsCard organizationId={organizationId}
                                           tenantId={tenantId}
                                           filters={filters}
                                           setFilters={setFilters}
                                           revision={revision} />
                  </div>
                </div>
              </div>
            </div>
          </React.Fragment> : null}
      </React.Fragment>
    )
  }

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-12">
          <SectionMenuBar items={ASSETS_MENU_ITEMS}
                          activeRoute={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.DEFINITIONS} />
        </div>
      </div>

      {content()}
    </React.Fragment>
  )

}
