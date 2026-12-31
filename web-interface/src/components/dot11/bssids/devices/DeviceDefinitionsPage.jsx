import React, {useEffect, useState} from "react";
import SectionMenuBar from "../../../shared/SectionMenuBar";
import ApiRoutes from "../../../../util/ApiRoutes";
import {filtersApplied} from "../../../../util/Tools";
import {BSSIDS_MENU_ITEMS} from "../BSSIDsMenuItems";
import usePageTitle from "../../../../util/UsePageTitle";
import PageActions from "../../../shared/PageActions";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import Filters from "../../../shared/filtering/Filters";
import useUrlFilters from "../../../shared/filtering/useUrlFilters";
import Dot11Service from "../../../../services/Dot11Service";
import {WIFI_DEVICE_DEFINITION_FILTER_FIELDS} from "./DeviceDefinitionFilterFields";
import DeviceDefinitionsStatus from "./DeviceDefinitionsStatus";
import DeviceDefinitionsTable from "./DeviceDefinitionsTable";
import {DEVICE_DEFINITIONS_HELP_LINKS} from "./DeviceDefinitionLinks";

const dot11Service = new Dot11Service();

const PER_PAGE = 25;

export default function DeviceDefinitionsPage() {

  usePageTitle("WiFi Device Definitions");

  const [filters, setFilters] = useUrlFilters(WIFI_DEVICE_DEFINITION_FILTER_FIELDS);

  const [orderColumn, setOrderColumn] = useState("name");
  const [orderDirection, setOrderDirection] = useState("ASC");

  const [definitions, setDefinitions] = useState(null);
  const [status, setStatus] = useState(null);
  const [failed, setFailed] = useState(false);
  const [revision, setRevision] = useState(new Date());

  const listed = JSON.stringify([filters, orderColumn, orderDirection]);
  const [paging, setPaging] = useState({listed: listed, page: 1});
  const page = paging.listed === listed ? paging.page : 1;
  const setPage = (p) => setPaging({listed: listed, page: p});

  useEffect(() => {
    const request = new AbortController();

    setDefinitions(null);
    setFailed(false);
    dot11Service.findDeviceDefinitions(filters, orderColumn, orderDirection, PER_PAGE, (page - 1) * PER_PAGE,
        (response) => {
          setStatus(response);

          if (response.definitions.length === 0 && response.total > 0 && page > 1) {
            setPage(Math.ceil(response.total / PER_PAGE));
          } else {
            setDefinitions(response);
          }
        }, () => setFailed(true), request.signal);

    return () => request.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [filters, orderColumn, orderDirection, page, revision]);

  const refresh = () => setRevision(new Date());

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-9">
            <SectionMenuBar items={BSSIDS_MENU_ITEMS}
                            activeRoute={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.INDEX} />
          </div>

          <div className="col-md-3 text-end">
            <PageActions help={DEVICE_DEFINITIONS_HELP_LINKS.DEFINITIONS} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Device Definitions"
                                       helpLink={DEVICE_DEFINITIONS_HELP_LINKS.DEFINITIONS}
                                       refreshAction={refresh} />

                {failed && !status ?
                    <div className="alert alert-warning mb-0">The device definitions could not be loaded.</div>
                    : <DeviceDefinitionsStatus status={status} />}
              </div>
            </div>
          </div>
        </div>

        {status && status.loaded ?
            <React.Fragment>
              <div className="row mt-3">
                <div className="col-md-12">
                  <div className="card">
                    <div className="card-body">
                      <CardTitleWithControls title="Definition Filters"
                                             helpLink={DEVICE_DEFINITIONS_HELP_LINKS.DEFINITIONS} />

                      <Filters filters={filters}
                               setFilters={setFilters}
                               fields={WIFI_DEVICE_DEFINITION_FILTER_FIELDS}
                               onMonitorsReady={() => {}} />
                    </div>
                  </div>
                </div>
              </div>

              <div className="row mt-3">
                <div className="col-md-12">
                  <div className="card">
                    <div className="card-body">
                      <CardTitleWithControls title="Definitions"
                                             helpLink={DEVICE_DEFINITIONS_HELP_LINKS.DEFINITIONS}
                                             refreshAction={refresh} />

                      <DeviceDefinitionsTable definitions={definitions}
                                              failed={failed}
                                              filtered={filtersApplied(filters)}
                                              page={page}
                                              setPage={setPage}
                                              perPage={PER_PAGE}
                                              orderColumn={orderColumn}
                                              setOrderColumn={setOrderColumn}
                                              orderDirection={orderDirection}
                                              setOrderDirection={setOrderDirection}
                                              setFilters={setFilters} />
                    </div>
                  </div>
                </div>
              </div>
            </React.Fragment> : null}
      </React.Fragment>
  )

}
