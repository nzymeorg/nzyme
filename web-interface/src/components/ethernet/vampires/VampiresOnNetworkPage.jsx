import React, {useEffect, useState} from "react";
import {Link} from "react-router-dom";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import LoadingSpinner from "../../misc/LoadingSpinner";
import ApiRoutes from "../../../util/ApiRoutes";
import usePageTitle from "../../../util/UsePageTitle";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import DeviceRecognitionService from "../../../services/ethernet/DeviceRecognitionService";
import {Presets} from "../../shared/timerange/TimeRange";
import {useUrlTimeRange} from "../../shared/timerange/TimeRangeSelector";
import Filters from "../../shared/filtering/Filters";
import useUrlFilters from "../../shared/filtering/useUrlFilters";
import DeviceDefinitionsUnavailableText from "../assets/recognition/DeviceDefinitionsUnavailableText";
import VampireFindingsHistogram from "./VampireFindingsHistogram";
import ActiveVampiresHistogram from "./ActiveVampiresHistogram";
import VampiresOnNetworkTable from "./VampiresOnNetworkTable";
import {VAMPIRE_FILTER_FIELDS} from "./VampireFilterFields";

const deviceRecognitionService = new DeviceRecognitionService();

const PER_PAGE = 25;

export default function VampiresOnNetworkPage() {

  usePageTitle("Vampires");

  const [organizationId, tenantId] = useSelectedTenant();
  const [timeRange, setTimeRange] = useUrlTimeRange(Presets.RELATIVE_DAYS_7);
  const [filters, setFilters] = useUrlFilters(VAMPIRE_FILTER_FIELDS);

  const [vampires, setVampires] = useState(null);
  const [definitionsAvailable, setDefinitionsAvailable] = useState(true);
  const [orderColumn, setOrderColumn] = useState("first_seen");
  const [orderDirection, setOrderDirection] = useState("DESC");
  const [revision, setRevision] = useState(0);

  // The page belongs to what is listed. Another selection starts at the first page without a request for the old one.
  const listed = JSON.stringify([organizationId, tenantId, timeRange, filters, orderColumn, orderDirection]);
  const [paging, setPaging] = useState({listed: listed, page: 1});
  const page = paging.listed === listed ? paging.page : 1;
  const setPage = (p) => setPaging({listed: listed, page: p});

  useEffect(() => {
    let current = true;

    setVampires(null);
    deviceRecognitionService.findRecognizedVampires(organizationId, tenantId, timeRange, filters, orderColumn,
      orderDirection, PER_PAGE, (page - 1) * PER_PAGE, (response) => {
        if (current) {
          setVampires(response);
          setDefinitionsAvailable(response.available);
        }
      });

    return () => { current = false; }
  }, [organizationId, tenantId, timeRange, filters, orderColumn, orderDirection, page, revision]);

  const refresh = () => setRevision((r) => r + 1);

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Active Vampires" timeRange={timeRange} refreshAction={refresh} />

              <ActiveVampiresHistogram timeRange={timeRange} setTimeRange={setTimeRange} revision={revision} />
            </div>
          </div>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Vampire Filters"
                                     timeRange={timeRange}
                                     setTimeRange={setTimeRange}
                                     helpLink="https://go.nzyme.org/ethernet-vampires" />

              <Filters filters={filters}
                       setFilters={setFilters}
                       fields={VAMPIRE_FILTER_FIELDS}
                       onMonitorsReady={() => {}} />
            </div>
          </div>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-md-6">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Newest Vampires" timeRange={timeRange} refreshAction={refresh} />

              <VampireFindingsHistogram kind="newest"
                                        filters={filters}
                                        setFilters={setFilters}
                                        timeRange={timeRange}
                                        revision={revision} />
            </div>
          </div>
        </div>

        <div className="col-md-6">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Recently Disappeared Vampires" timeRange={timeRange} refreshAction={refresh} />

              <VampireFindingsHistogram kind="disappeared"
                                        filters={filters}
                                        setFilters={setFilters}
                                        timeRange={timeRange}
                                        revision={revision} />
            </div>
          </div>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Vampires on the Network" timeRange={timeRange} refreshAction={refresh} />

              <p className="text-muted">
                Assets that were recognized as a vampire and were on the network in the selected time range. Alerts
                are configured in the <Link to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.VAMPIRES}>vampire alerting</Link>.
              </p>

              {!definitionsAvailable ?
                <div className="alert alert-warning">
                  <DeviceDefinitionsUnavailableText /> Vampires that were found before stay listed.
                </div> : null}

              {vampires
                ? <VampiresOnNetworkTable vampires={vampires}
                                          setFilters={setFilters}
                                          page={page}
                                          setPage={setPage}
                                          perPage={PER_PAGE}
                                          orderColumn={orderColumn}
                                          setOrderColumn={setOrderColumn}
                                          orderDirection={orderDirection}
                                          setOrderDirection={setOrderDirection} />
                : <LoadingSpinner />}
            </div>
          </div>
        </div>
      </div>
    </React.Fragment>
  )

}
