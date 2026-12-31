import {Link} from "react-router-dom";
import React from "react";
import numeral from "numeral";
import Paginator from "../../../../misc/Paginator";
import LoadingSpinner from "../../../../misc/LoadingSpinner";
import ApiRoutes from "../../../../../util/ApiRoutes";
import {filtersApplied} from "../../../../../util/Tools";
import ColumnSorting from "../../../../shared/ColumnSorting";
import LoadError from "../../../../shared/LoadError";
import FilterValueIcon from "../../../../shared/filtering/FilterValueIcon";
import {EVENT_TYPE_FILTER_FIELDS} from "./EventTypeFilterFields";

function EventTypesTable({organizationId, eventTypes, error, perPage, setPage, page, orderColumn, setOrderColumn,
                          orderDirection, setOrderDirection, filters, setFilters}) {

  if (error) {
    return <LoadError error={error} name="event types" />
  }

  if (!eventTypes) {
    return <LoadingSpinner />
  }

  if (eventTypes.count === 0) {
    return (
        <div className="alert alert-info mb-0">
          {filtersApplied(filters) ? "No event types match the current filters." : "No event types."}
        </div>
    )
  }

  const sorting = (column) => (
      <ColumnSorting thisColumn={column}
                     orderColumn={orderColumn}
                     setOrderColumn={setOrderColumn}
                     orderDirection={orderDirection}
                     setOrderDirection={setOrderDirection} />
  );

  const filter = (field, value) => (
      <FilterValueIcon setFilters={setFilters}
                       fields={EVENT_TYPE_FILTER_FIELDS}
                       filters={filters ? filters : {}}
                       field={field}
                       value={value} />
  );

  return (
      <React.Fragment>
        <p className="mb-2 mt-0">
          <strong>Total:</strong> {numeral(eventTypes.count).format("0,0")}
        </p>

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th>Category {sorting("category")}</th>
            <th>Name {sorting("name")}</th>
            <th>Subscriptions {sorting("subscriptions")}</th>
            <th>&nbsp;</th>
          </tr>
          </thead>
          <tbody>
          {eventTypes.types.map((type) => {
            return (
                <tr key={type.id}>
                  <td title={type.category_id}>{type.category_name}{filter("category", type.category_name)}</td>
                  <td title={type.id}>{type.name}</td>
                  <td>
                    {numeral(type.subscriptions.length).format("0,0")}
                    {filter("subscriptions", type.subscriptions.length)}
                  </td>
                  <td>
                    <Link to={organizationId ? ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.EVENTS.SUBSCRIPTIONS.DETAILS(organizationId, type.id.toLowerCase()) : ApiRoutes.SYSTEM.EVENTS.SUBSCRIPTIONS.DETAILS(type.id.toLowerCase())}>Manage</Link>
                  </td>
                </tr>
            )
          })}
          </tbody>
        </table>

        <Paginator itemCount={eventTypes.count} perPage={perPage} setPage={setPage} page={page} />
      </React.Fragment>
  )

}

export default EventTypesTable;
