import React, {useEffect, useState} from "react";
import SystemService from "../../../../services/SystemService";
import Filters from "../../../shared/filtering/Filters";
import useUrlFilters from "../../../shared/filtering/useUrlFilters";
import EventTypesTable from "../shared/subscriptions/EventTypesTable";
import {EVENT_TYPE_FILTER_FIELDS, EVENT_TYPE_FILTERS_URL_PARAMETER} from "../shared/subscriptions/EventTypeFilterFields";

const systemService = new SystemService();

const PER_PAGE = 15;

const CATEGORIES = ["AUTHENTICATION", "HEALTH_INDICATOR"];
const ORGANIZATION_CATEGORIES = ["AUTHENTICATION"];

function EventSubscriptions({organizationId = undefined}) {

  const [filters, setFilters] = useUrlFilters(EVENT_TYPE_FILTER_FIELDS, null, EVENT_TYPE_FILTERS_URL_PARAMETER);
  const [orderColumn, setOrderColumn] = useState("category");
  const [orderDirection, setOrderDirection] = useState("ASC");
  const [page, setPage] = useState(1);

  const [eventTypes, setEventTypes] = useState(null);
  const [error, setError] = useState(null);

  useEffect(() => {
    const request = new AbortController();

    setEventTypes(null);
    setError(null);
    systemService.findAllEventTypes(organizationId, organizationId ? ORGANIZATION_CATEGORIES : CATEGORIES, filters,
        orderColumn, orderDirection, PER_PAGE, (page - 1) * PER_PAGE, setEventTypes, setError, request.signal);

    return () => request.abort();
  }, [organizationId, filters, orderColumn, orderDirection, page])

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
        <Filters filters={filters}
                 setFilters={applyFilters}
                 fields={EVENT_TYPE_FILTER_FIELDS}
                 urlParameter={EVENT_TYPE_FILTERS_URL_PARAMETER}
                 onMonitorsReady={() => {}} />

        <div className="mt-3">
          <EventTypesTable eventTypes={eventTypes}
                           error={error}
                           organizationId={organizationId}
                           perPage={PER_PAGE}
                           setPage={setPage}
                           page={page}
                           orderColumn={orderColumn}
                           setOrderColumn={applyOrderColumn}
                           orderDirection={orderDirection}
                           setOrderDirection={applyOrderDirection}
                           filters={filters}
                           setFilters={applyFilters} />
        </div>
      </React.Fragment>
  )

}

export default EventSubscriptions;
