import React, {useContext, useEffect, useState} from "react";
import {Link} from "react-router-dom";
import {UserContext} from "../../../../App";
import {filtersApplied, userHasPermission} from "../../../../util/Tools";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import SectionMenuBar from "../../../shared/SectionMenuBar";
import ApiRoutes from "../../../../util/ApiRoutes";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import PageActions from "../../../shared/PageActions";
import Filters from "../../../shared/filtering/Filters";
import useUrlFilters from "../../../shared/filtering/useUrlFilters";
import Dot11Service from "../../../../services/Dot11Service";
import usePageTitle from "../../../../util/UsePageTitle";
import LoadError from "../../../shared/LoadError";
import {BANDITS_MENU_ITEMS} from "../BanditsMenuItems";
import {BANDITS_HELP_LINKS} from "../BanditLinks";
import BanditExclusionsTable from "./BanditExclusionsTable";
import {BANDIT_EXCLUSIONS_FILTER_FIELDS} from "./BanditExclusionsFilterFields";

const dot11Service = new Dot11Service();

export default function BanditExclusionsPage() {

  usePageTitle("WiFi Bandit Exclusions");

  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const canManage = userHasPermission(user, "dot11_monitoring_manage");

  const [filters, setFilters] = useUrlFilters(BANDIT_EXCLUSIONS_FILTER_FIELDS);
  const [orderColumn, setOrderColumn] = useState("name");
  const [orderDirection, setOrderDirection] = useState("ASC");

  const [exclusions, setExclusions] = useState(null);
  const [exclusionsError, setExclusionsError] = useState(null);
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
    let active = true;

    setExclusions(null);
    setExclusionsError(null);
    dot11Service.findBanditExclusions(organizationId, tenantId, filters, orderColumn, orderDirection, perPage,
        (page - 1) * perPage, (response) => active && setExclusions(response),
        (error) => active && setExclusionsError(error));

    return () => {
      active = false;
    }
  }, [organizationId, tenantId, filters, orderColumn, orderDirection, page, revision]);

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-9">
            <SectionMenuBar items={BANDITS_MENU_ITEMS} activeRoute={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.INDEX} />
          </div>

          <div className="col-md-3 text-end">
            <PageActions help={BANDITS_HELP_LINKS.EXCLUSIONS} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Filters" />

                <Filters filters={filters}
                         setFilters={applyFilters}
                         fields={BANDIT_EXCLUSIONS_FILTER_FIELDS}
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
                                       helpLink={BANDITS_HELP_LINKS.EXCLUSIONS}
                                       refreshAction={() => setRevision(new Date())} />

                <p className="text-muted">
                  Up to 5,000 exclusions can be created.
                </p>

                {canManage ?
                    <p>
                      <Link to={ApiRoutes.DOT11.BANDITS.EXCLUSIONS.CREATE} className="btn btn-sm btn-primary">
                        Create Exclusion
                      </Link>
                    </p> : null}

                {exclusionsError ? <LoadError error={exclusionsError} name="exclusions" /> :
                <BanditExclusionsTable exclusions={exclusions}
                                       page={page}
                                       setPage={setPage}
                                       perPage={perPage}
                                       orderColumn={orderColumn}
                                       setOrderColumn={applyOrderColumn}
                                       orderDirection={orderDirection}
                                       setOrderDirection={applyOrderDirection}
                                       filterFields={BANDIT_EXCLUSIONS_FILTER_FIELDS}
                                       setFilters={applyFilters}
                                       filtered={filtersApplied(filters)} />}
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
