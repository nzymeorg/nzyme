import {Link} from "react-router-dom";
import React, {useEffect, useState} from "react";
import numeral from "numeral";
import LoadingSpinner from "../../misc/LoadingSpinner";
import DetectionAlertsService from "../../../services/DetectionAlertsService";
import Paginator from "../../misc/Paginator";
import Subsystem from "../../misc/Subsystem";
import ApiRoutes from "../../../util/ApiRoutes";
import {filtersApplied} from "../../../util/Tools";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import ColumnSorting from "../../shared/ColumnSorting";
import LoadError from "../../shared/LoadError";
import Filters from "../../shared/filtering/Filters";
import FilterValueIcon from "../../shared/filtering/FilterValueIcon";
import useUrlFilters from "../../shared/filtering/useUrlFilters";
import {ALERT_SUBSCRIPTION_FILTER_FIELDS} from "./AlertSubscriptionFilterFields";

const detectionAlertService = new DetectionAlertsService();

const PER_PAGE = 25;

function AlertSubscriptionsTable() {

  const [organizationId] = useSelectedTenant();

  const [filters, setFilters] = useUrlFilters(ALERT_SUBSCRIPTION_FILTER_FIELDS);
  const [orderColumn, setOrderColumn] = useState("name");
  const [orderDirection, setOrderDirection] = useState("ASC");
  const [page, setPage] = useState(1);

  const [types, setTypes] = useState(null);
  const [error, setError] = useState(null);

  useEffect(() => {
    const request = new AbortController();

    setTypes(null);
    setError(null);
    detectionAlertService.findAllAlertTypes(organizationId, filters, orderColumn, orderDirection, PER_PAGE,
        (page - 1) * PER_PAGE, setTypes, setError, request.signal);

    return () => request.abort();
  }, [organizationId, filters, orderColumn, orderDirection, page]);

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

  const sorting = (column) => (
      <ColumnSorting thisColumn={column}
                     orderColumn={orderColumn}
                     setOrderColumn={applyOrderColumn}
                     orderDirection={orderDirection}
                     setOrderDirection={applyOrderDirection} />
  );

  const filter = (field, value) => (
      <FilterValueIcon setFilters={applyFilters} fields={ALERT_SUBSCRIPTION_FILTER_FIELDS} field={field} value={value} />
  );

  const table = () => {
    if (error) {
      return <LoadError error={error} name="detection types" />
    }

    if (!types) {
      return <LoadingSpinner />
    }

    if (types.total === 0) {
      return (
          <div className="alert alert-info mb-0">
            {filtersApplied(filters) ? "No detection types match the current filters." : "No detection types."}
          </div>
      )
    }

    return (
        <React.Fragment>
          <p className="mb-2 mt-0">
            <strong>Total:</strong> {numeral(types.total).format("0,0")}
          </p>

          <table className="table table-sm table-hover table-striped">
            <thead>
            <tr>
              <th>Detection Name {sorting("name")}</th>
              <th>Subsystem {sorting("subsystem")}</th>
              <th>Subscriptions {sorting("subscriptions")}</th>
            </tr>
            </thead>
            <tbody>
            {types.types.map((type) => {
              return (
                  <tr key={type.name}>
                    <td>
                      <Link to={ApiRoutes.ALERTS.SUBSCRIPTIONS.DETAILS(type.name.toLowerCase())}>
                        {type.title}
                      </Link>
                    </td>
                    <td><Subsystem subsystem={type.subsystem} />{filter("subsystem", type.subsystem)}</td>
                    <td>
                      {numeral(type.subscriptions.length).format("0,0")}
                      {filter("subscriptions", type.subscriptions.length)}
                    </td>
                  </tr>
              )
            })}
            </tbody>
          </table>

          <Paginator itemCount={types.total} perPage={PER_PAGE} setPage={setPage} page={page} />
        </React.Fragment>
    )
  }

  return (
      <React.Fragment>
        <Filters filters={filters}
                 setFilters={applyFilters}
                 fields={ALERT_SUBSCRIPTION_FILTER_FIELDS}
                 onMonitorsReady={() => {}} />

        <div className="mt-3">
          {table()}
        </div>
      </React.Fragment>
  )

}

export default AlertSubscriptionsTable;
