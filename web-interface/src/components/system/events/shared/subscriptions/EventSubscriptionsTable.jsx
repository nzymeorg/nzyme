import {Link} from "react-router-dom";
import React, {useState} from "react";
import numeral from "numeral";
import ApiRoutes from "../../../../../util/ApiRoutes";
import ColumnSorting from "../../../../shared/ColumnSorting";
import Paginator from "../../../../misc/Paginator";
import {sortRows} from "../../../../ethernet/assets/details/AssetProfileHelpers";

const PER_PAGE = 10;

const VALUES = {
  name: (sub) => sub.action_name,
  type: (sub) => sub.action_type_human_readable
}

function EventSubscriptionsTable(props) {

  const organizationId = props.organizationId;
  const subscriptions = props.subscriptions;
  const onUnsubscribeClick = props.onUnsubscribeClick;

  const [orderColumn, setOrderColumn] = useState("name");
  const [orderDirection, setOrderDirection] = useState("ASC");
  const [page, setPage] = useState(1);

  if (!subscriptions || subscriptions.length === 0) {
    return (
        <div className="alert alert-info mb-0">
          There are no subscribed actions.
        </div>
    )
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

  const byId = [...subscriptions].sort((a, b) => String(a.subscription_id).localeCompare(String(b.subscription_id)));
  const sorted = sortRows(byId, orderColumn, orderDirection, VALUES);

  const lastPage = Math.max(1, Math.ceil(sorted.length / PER_PAGE));
  const shownPage = Math.min(page, lastPage);

  return (
      <React.Fragment>
        <p className="mb-2 mt-0"><strong>Total:</strong> {numeral(sorted.length).format("0,0")}</p>

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th>Name {sorting("name")}</th>
            <th>Type {sorting("type")}</th>
            <th>&nbsp;</th>
          </tr>
          </thead>
          <tbody>
          {sorted.slice((shownPage - 1) * PER_PAGE, shownPage * PER_PAGE).map((sub) => {
            return (
                <tr key={sub.subscription_id}>
                  <td>
                    <Link to={organizationId
                        ? ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.ORGANIZATIONS.EVENTS.ACTIONS.DETAILS(organizationId, sub.action_id)
                        : ApiRoutes.SYSTEM.EVENTS.ACTIONS.DETAILS(sub.action_id)}>
                      {sub.action_name}
                    </Link>
                  </td>
                  <td title={sub.action_type}>{sub.action_type_human_readable}</td>
                  <td>
                    <a href="#" onClick={(e) => { e.preventDefault(); onUnsubscribeClick(sub.subscription_id); }}>Unsubscribe</a>
                  </td>
                </tr>
            )
          })}
          </tbody>
        </table>

        {sorted.length > PER_PAGE ?
            <Paginator itemCount={sorted.length} perPage={PER_PAGE} setPage={setPage} page={shownPage} /> : null}
      </React.Fragment>
  )

}

export default EventSubscriptionsTable;
