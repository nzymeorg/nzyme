import React, {useContext, useEffect, useState} from "react";
import {Link} from "react-router-dom";
import SectionMenuBar from "../../../../shared/SectionMenuBar";
import ApiRoutes from "../../../../../util/ApiRoutes";
import usePageTitle from "../../../../../util/UsePageTitle";
import useSelectedTenant from "../../../../system/tenantselector/useSelectedTenant";
import CardTitleWithControls from "../../../../shared/CardTitleWithControls";
import Filters from "../../../../shared/filtering/Filters";
import useUrlFilters from "../../../../shared/filtering/useUrlFilters";
import DeviceRecognitionService from "../../../../../services/ethernet/DeviceRecognitionService";
import {ASSETS_MENU_ITEMS} from "../../AssetsMenuItems";
import {DEVICE_RECOGNITION_EXCLUSIONS_FILTER_FIELDS} from "./DeviceRecognitionExclusionsFilterFields";
import {UserContext} from "../../../../../App";
import {userHasPermission} from "../../../../../util/Tools";
import DeviceRecognitionExclusionsTable from "./DeviceRecognitionExclusionsTable";

const deviceRecognitionService = new DeviceRecognitionService();

export default function DeviceRecognitionExclusionsPage() {

  usePageTitle("Device Recognition Exclusions");

  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const canEdit = userHasPermission(user, "ethernet_assets_manage");

  const [filters, setFilters] = useUrlFilters(DEVICE_RECOGNITION_EXCLUSIONS_FILTER_FIELDS);
  const [orderColumn, setOrderColumn] = useState("name");
  const [orderDirection, setOrderDirection] = useState("ASC");

  const [exclusions, setExclusions] = useState(null);
  const [page, setPage] = useState(1);
  const [revision, setRevision] = useState(new Date());

  const perPage = 25;

  const applyFilters = (newFilters) => {
    setPage(1);
    setFilters(newFilters);
  }

  const applyOrderColumn = (column) => {
    setPage(1);
    setOrderColumn(column);
  }

  const applyOrderDirection = (direction) => {
    setPage(1);
    setOrderDirection(direction);
  }

  useEffect(() => {
    let current = true;

    setExclusions(null);
    deviceRecognitionService.findAllExclusions(
      organizationId, tenantId, filters, orderColumn, orderDirection, perPage, (page-1)*perPage, (found) => {
        if (current) {
          setExclusions(found);
        }
      }
    );

    return () => { current = false; };
  }, [organizationId, tenantId, filters, orderColumn, orderDirection, page, revision]);

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-12">
          <SectionMenuBar items={ASSETS_MENU_ITEMS}
                          activeRoute={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.INDEX}/>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Filters" />

              <Filters filters={filters}
                       setFilters={applyFilters}
                       fields={DEVICE_RECOGNITION_EXCLUSIONS_FILTER_FIELDS}
                       onMonitorsReady={() => {}} />
            </div>
          </div>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Device Recognition Exclusions"
                                     refreshAction={() => setRevision(new Date())}
                                     helpLink="https://go.nzyme.org/ethernet-device-recognition-exclusions" />

              <p className="text-muted">
                Exclusions keep assets from being recognized as a device, or from raising an alert when they are
                recognized as a vampire.
              </p>

              {canEdit ?
                <p>
                  <Link to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.CREATE} className="btn btn-sm btn-primary">
                    Create Exclusion
                  </Link>
                </p> : null}

              <DeviceRecognitionExclusionsTable exclusions={exclusions}
                                                page={page}
                                                setPage={setPage}
                                                perPage={perPage}
                                                orderColumn={orderColumn}
                                                setOrderColumn={applyOrderColumn}
                                                orderDirection={orderDirection}
                                                setOrderDirection={applyOrderDirection}
                                                filterFields={DEVICE_RECOGNITION_EXCLUSIONS_FILTER_FIELDS}
                                                setFilters={applyFilters} />
            </div>
          </div>
        </div>
      </div>
    </React.Fragment>
  )

}
