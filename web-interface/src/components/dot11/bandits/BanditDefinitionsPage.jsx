import React, {useEffect, useState} from "react";
import {Link} from "react-router-dom";
import SectionMenuBar from "../../shared/SectionMenuBar";
import ApiRoutes from "../../../util/ApiRoutes";
import {filtersApplied} from "../../../util/Tools";
import {BANDITS_MENU_ITEMS} from "./BanditsMenuItems";
import usePageTitle from "../../../util/UsePageTitle";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import PageActions from "../../shared/PageActions";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import Filters from "../../shared/filtering/Filters";
import useUrlFilters from "../../shared/filtering/useUrlFilters";
import Dot11Service from "../../../services/Dot11Service";
import {BANDIT_DEFINITION_FILTER_FIELDS} from "./BanditDefinitionFilterFields";
import BanditDefinitionsStatus from "./BanditDefinitionsStatus";
import BanditDefinitionsTable from "./BanditDefinitionsTable";
import {BANDITS_HELP_LINKS} from "./BanditLinks";

const dot11Service = new Dot11Service();

const PER_PAGE = 25;

export default function BanditDefinitionsPage() {

  usePageTitle("WiFi Bandit Definitions");

  const [organizationId, tenantId] = useSelectedTenant();
  const [filters, setFilters] = useUrlFilters(BANDIT_DEFINITION_FILTER_FIELDS);

  const [orderColumn, setOrderColumn] = useState("name");
  const [orderDirection, setOrderDirection] = useState("ASC");

  const [definitions, setDefinitions] = useState(null);
  const [status, setStatus] = useState(null);
  const [failed, setFailed] = useState(false);
  const [revision, setRevision] = useState(new Date());

  const listed = JSON.stringify([organizationId, tenantId, filters, orderColumn, orderDirection]);
  const [paging, setPaging] = useState({listed: listed, page: 1});
  const page = paging.listed === listed ? paging.page : 1;
  const setPage = (p) => setPaging({listed: listed, page: p});

  useEffect(() => setStatus(null), [organizationId, tenantId]);

  useEffect(() => {
    const request = new AbortController();

    setDefinitions(null);
    setFailed(false);
    dot11Service.findBanditDefinitions(organizationId, tenantId, filters, orderColumn, orderDirection, PER_PAGE,
        (page - 1) * PER_PAGE, (response) => {
          setStatus(response);

          if (response.definitions.length === 0 && response.total > 0 && page > 1) {
            setPage(Math.ceil(response.total / PER_PAGE));
          } else {
            setDefinitions(response);
          }
        }, () => setFailed(true), request.signal);

    return () => request.abort();
  }, [organizationId, tenantId, filters, orderColumn, orderDirection, page, revision]);

  const refresh = () => setRevision(new Date());

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-9">
            <SectionMenuBar items={BANDITS_MENU_ITEMS}
                            activeRoute={ApiRoutes.DOT11.BANDITS.DEFINITIONS} />
          </div>

          <div className="col-md-3 text-end">
            <PageActions help={BANDITS_HELP_LINKS.DEFINITIONS} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Bandit Definitions" helpLink={BANDITS_HELP_LINKS.DEFINITIONS} refreshAction={refresh} />

                {failed && !status ?
                    <div className="alert alert-warning mb-0">The bandit definitions could not be loaded.</div>
                    : <BanditDefinitionsStatus status={status} />}
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Definition Filters" helpLink={BANDITS_HELP_LINKS.DEFINITIONS} />

                <Filters filters={filters}
                         setFilters={setFilters}
                         fields={BANDIT_DEFINITION_FILTER_FIELDS}
                         onMonitorsReady={() => {}} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Definitions" helpLink={BANDITS_HELP_LINKS.DEFINITIONS} refreshAction={refresh} />

                <p className="text-muted">
                  Up to 500 custom bandits can be created.
                </p>

                <p>
                  <Link to={ApiRoutes.DOT11.BANDITS.CREATE} className="btn btn-sm btn-primary">
                    Create Custom Bandit
                  </Link>
                </p>

                <BanditDefinitionsTable definitions={definitions}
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
      </React.Fragment>
  )

}
