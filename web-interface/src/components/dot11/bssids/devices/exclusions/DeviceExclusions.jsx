import React, {useContext, useEffect, useState} from "react";
import {Link} from "react-router-dom";
import {UserContext} from "../../../../../App";
import {userHasPermission} from "../../../../../util/Tools";
import ApiRoutes from "../../../../../util/ApiRoutes";
import CardTitleWithControls from "../../../../shared/CardTitleWithControls";
import Filters from "../../../../shared/filtering/Filters";
import useUrlFilters from "../../../../shared/filtering/useUrlFilters";
import LoadError from "../../../../shared/LoadError";
import Dot11Service from "../../../../../services/Dot11Service";
import {DEVICE_DEFINITIONS_HELP_LINKS} from "../DeviceDefinitionLinks";
import {DEVICE_EXCLUSIONS_FILTER_FIELDS, DEVICE_EXCLUSIONS_FILTERS_URL_PARAMETER} from "./DeviceExclusionsFilterFields";
import DeviceExclusionsTable from "./DeviceExclusionsTable";

const dot11Service = new Dot11Service();

const PER_PAGE = 25;

export default function DeviceExclusions({organizationId, tenantId}) {

  const user = useContext(UserContext);

  const [filters, setFilters] = useUrlFilters(DEVICE_EXCLUSIONS_FILTER_FIELDS, null,
      DEVICE_EXCLUSIONS_FILTERS_URL_PARAMETER);
  const [exclusions, setExclusions] = useState(null);
  const [error, setError] = useState(null);
  const [page, setPage] = useState(1);
  const [orderColumn, setOrderColumn] = useState("name");
  const [orderDirection, setOrderDirection] = useState("ASC");
  const [revision, setRevision] = useState(new Date());

  useEffect(() => {
    const request = new AbortController();

    setExclusions(null);
    setError(null);
    dot11Service.findDeviceExclusions(organizationId, tenantId, filters, orderColumn, orderDirection, PER_PAGE,
        (page - 1) * PER_PAGE, setExclusions, setError, request.signal);

    return () => request.abort();
  }, [organizationId, tenantId, filters, orderColumn, orderDirection, page, revision]);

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

  return (
      <React.Fragment>
        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Device Definition Exclusions"
                                       helpLink={DEVICE_DEFINITIONS_HELP_LINKS.EXCLUSIONS}
                                       refreshAction={() => setRevision(new Date())} />

                <p className="text-muted">
                  An exclusion keeps BSSIDs from being recognized by the device definitions.
                </p>

                {userHasPermission(user, "dot11_monitoring_manage") ?
                    <p>
                      <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.EXCLUSIONS.CREATE}
                            className="btn btn-sm btn-primary">
                        Create Exclusion
                      </Link>
                    </p> : null}

                <div className="mb-3">
                  <Filters filters={filters}
                           setFilters={applyFilters}
                           fields={DEVICE_EXCLUSIONS_FILTER_FIELDS}
                           urlParameter={DEVICE_EXCLUSIONS_FILTERS_URL_PARAMETER}
                           onMonitorsReady={() => {}} />
                </div>

                {error ? <LoadError error={error} name="exclusions" />
                    : <DeviceExclusionsTable exclusions={exclusions}
                                             page={page}
                                             setPage={setPage}
                                             perPage={PER_PAGE}
                                             orderColumn={orderColumn}
                                             setOrderColumn={applyOrderColumn}
                                             orderDirection={orderDirection}
                                             setOrderDirection={applyOrderDirection}
                                             filters={filters}
                                             setFilters={applyFilters} />}
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
