import React, {useEffect, useState} from "react";
import {Link} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import ApiRoutes from "../../../util/ApiRoutes";
import MonitorsService from "../../../services/MonitorsService";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import ColumnSorting from "../../shared/ColumnSorting";
import GenericWidgetLoadingSpinner from "../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../misc/Paginator";
import {CONNECT_MONITORS_HELP_LINKS} from "../shared/MonitorNavigation";

const monitorsService = new MonitorsService();

const PER_PAGE = 10;

const sortValue = (exclusion, column) => {
  switch (column) {
    case "enabled":
      return exclusion.enabled ? 0 : 1;
    case "updated_at":
      return moment(exclusion.updated_at).valueOf();
    default:
      return exclusion.name.toLowerCase();
  }
}

export default function MonitorExclusionsCard({monitor, canManage}) {

  const [exclusions, setExclusions] = useState(null);
  const [failed, setFailed] = useState(false);
  const [orderColumn, setOrderColumn] = useState("name");
  const [orderDirection, setOrderDirection] = useState("ASC");
  const [page, setPage] = useState(1);
  const [revision, setRevision] = useState(new Date());

  useEffect(() => {
    const request = new AbortController();

    setFailed(false);
    monitorsService.findExclusions(monitor.uuid, setExclusions, () => setFailed(true), request.signal);

    return () => request.abort();
  }, [monitor.uuid, revision]);

  useEffect(() => setPage(1), [orderColumn, orderDirection]);

  const sorting = (column) => (
    <ColumnSorting thisColumn={column}
                   orderColumn={orderColumn}
                   setOrderColumn={setOrderColumn}
                   orderDirection={orderDirection}
                   setOrderDirection={setOrderDirection} />
  );

  const table = () => {
    if (failed && !exclusions) {
      return <div className="alert alert-warning mb-0">The exclusions could not be loaded.</div>
    }

    if (!exclusions) {
      return <GenericWidgetLoadingSpinner height={100} />
    }

    if (exclusions.total === 0) {
      return <div className="alert alert-info mb-0">No exclusions created.</div>
    }

    const sorted = [...exclusions.exclusions].sort((a, b) => {
      const x = sortValue(a, orderColumn);
      const y = sortValue(b, orderColumn);
      const order = x < y ? -1 : (x > y ? 1 : a.name.localeCompare(b.name));

      return orderDirection === "ASC" ? order : -order;
    });

    const lastPage = Math.max(1, Math.ceil(sorted.length / PER_PAGE));
    const shownPage = Math.min(page, lastPage);

    return (
      <React.Fragment>
        <p className="mb-2 mt-0">
          <strong>Total:</strong> {numeral(exclusions.total).format("0,0")}
        </p>

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th>Name {sorting("name")}</th>
            <th>Description</th>
            <th>Status {sorting("enabled")}</th>
            <th>Last Updated {sorting("updated_at")}</th>
          </tr>
          </thead>
          <tbody>
          {sorted.slice((shownPage - 1) * PER_PAGE, shownPage * PER_PAGE).map((exclusion) => {
            return (
              <tr key={exclusion.uuid}>
                <td className="text-break" style={{maxWidth: 320}}>
                  <Link to={ApiRoutes.ALERTS.MONITORS.EXCLUSIONS.DETAILS(monitor.uuid, exclusion.uuid)}>
                    <bdi>{exclusion.name}</bdi>
                  </Link>
                </td>
                <td className="text-break">
                  {exclusion.description ? exclusion.description
                    : <span className="text-muted">No description.</span>}
                </td>
                <td>{exclusion.enabled ? "Enabled" : <span className="text-warning">Disabled</span>}</td>
                <td title={moment(exclusion.updated_at).format()}>{moment(exclusion.updated_at).fromNow()}</td>
              </tr>
            )
          })}
          </tbody>
        </table>

        <Paginator itemCount={sorted.length} perPage={PER_PAGE} setPage={setPage} page={shownPage} />
      </React.Fragment>
    )
  }

  const full = exclusions && exclusions.total >= exclusions.maximum;

  return (
    <div className="card">
      <div className="card-body">
        <CardTitleWithControls title="Exclusions"
                               helpLink={CONNECT_MONITORS_HELP_LINKS.EXCLUSIONS}
                               refreshAction={() => setRevision(new Date())} />

        <p className="text-muted">
          What matches the filters of an enabled exclusion is not counted by this monitor.
        </p>

        {canManage && exclusions ?
          <p>
            {full ?
              <span className="text-muted">
                A monitor can have {numeral(exclusions.maximum).format("0,0")} exclusions.
              </span>
              : <Link to={ApiRoutes.ALERTS.MONITORS.EXCLUSIONS.CREATE(monitor.uuid)}
                      className="btn btn-sm btn-primary">
                Create Exclusion
              </Link>}
          </p> : null}

        {table()}
      </div>
    </div>
  )

}
