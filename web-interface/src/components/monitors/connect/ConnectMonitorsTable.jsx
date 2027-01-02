import React from "react";
import {Link} from "react-router-dom";
import numeral from "numeral";
import {filtersApplied, truncate} from "../../../util/Tools";
import ApiRoutes from "../../../util/ApiRoutes";
import GenericWidgetLoadingSpinner from "../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../misc/Paginator";
import ColumnSorting from "../../shared/ColumnSorting";
import FilterValueIcon from "../../shared/filtering/FilterValueIcon";
import MonitorType, {monitorTypeIsKnown} from "../shared/MonitorType";
import MonitorStatusIndicator from "../shared/MonitorStatusIndicator";
import {MonitorAlertingState, MonitorEnabledState} from "../shared/MonitorState";
import monitorBulkAction from "../shared/monitorBulkAction";
import MonitorsService from "../../../services/MonitorsService";
import FindingsBulkActions from "../../ethernet/assets/identity/FindingsBulkActions";
import useRowSelection from "../../ethernet/assets/identity/useRowSelection";
import {SelectAllRowsCell, SelectRowCell} from "../../ethernet/assets/identity/RowSelectionCells";

const monitorsService = new MonitorsService();

// A definition and a monitor of an earlier definition can share an ID.
const rowKey = (definition) => definition.monitor_uuid || "definition:" + definition.id;

export default function ConnectMonitorsTable({definitions, connectEnabled, failed, filters, fields, canManage, bulk,
                                               enabling, onEnable, page, setPage, perPage, orderColumn, setOrderColumn,
                                               orderDirection, setOrderDirection, setFilters}) {

  const rows = definitions ? definitions.definitions.map((d) => ({...d, row_key: rowKey(d)})) : [];
  const selection = useRowSelection(rows, "row_key");

  if (failed) {
    return <div className="alert alert-warning mb-0">The monitors from Nzyme Connect could not be loaded.</div>
  }

  if (!definitions) {
    return <GenericWidgetLoadingSpinner height={150} />
  }

  if (definitions.total === 0) {
    return (
      <div className="alert alert-info mb-0">
        {filtersApplied(filters) ? "No monitors from Nzyme Connect match the current filters."
          : "Nzyme Connect provides no monitors for this data to your cluster."}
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

  const filter = (field, value) => {
    if (!fields[field]) {
      return null;
    }

    return (
      <FilterValueIcon setFilters={setFilters} fields={fields} filters={filters} field={field} value={value} />
    )
  }

  const status = (definition) => {
    if (!definition.monitor_uuid) {
      return definition.needs_newer_version ? "Needs Newer Version"
        : <span className="text-muted">Not Enabled</span>
    }

    if (!definition.provided) {
      return connectEnabled ? "No Longer Provided" : "Nzyme Connect Not Set Up";
    }

    return (
      <React.Fragment>
        <MonitorEnabledState enabled={definition.enabled} />
        {definition.needs_newer_version ? ", Needs Newer Version" : null}
      </React.Fragment>
    )
  }

  const statusFilter = (definition) => definition.needs_newer_version
    ? filter("needs_newer_version", "true")
    : filter("enabled", definition.enabled ? "true" : "false");

  const indicator = (definition) => {
    if (!definition.monitor_uuid) {
      return <i className="fa-solid fa-circle text-muted"
                title={definition.needs_newer_version ? "Monitor needs a newer version of Nzyme."
                  : "Monitor is not enabled."}></i>
    }

    return <MonitorStatusIndicator monitor={{
      enabled: definition.enabled, alerted: definition.alerted, evaluation_timed_out: definition.evaluation_timed_out,
      alerting_enabled: definition.alerting_enabled,
      connect: {available: definition.provided, connect_enabled: connectEnabled}
    }} />
  }

  const enableLink = (definition) => {
    if (enabling) {
      return <span className="text-muted">{enabling === definition.id ? "Enabling ..." : "Enable"}</span>
    }

    return <a href="#" onClick={(e) => { e.preventDefault(); onEnable(definition); }}>Enable</a>
  }

  const link = (definition) => definition.monitor_uuid
    ? ApiRoutes.ALERTS.MONITORS.DETAILS(definition.monitor_uuid)
    : ApiRoutes.ALERTS.MONITORS.CONNECT.DETAILS(definition.id);

  const checked = () => rows.filter((row) => selection.selected.includes(row.row_key));

  const bulkAction = (action) => monitorBulkAction({selection: selection, onChanged: bulk.onChanged, ...action});

  const alertingAction = (enabled) => bulkAction({
    label: enabled ? "Enable Alerting" : "Disable Alerting",
    selectedLabel: (enabled ? "Enable" : "Disable") + " alerting for selected",
    targets: () => checked().filter((row) => row.monitor_uuid).map((row) => row.monitor_uuid),
    apply: (uuids, onSuccess, onError) => monitorsService.applyToMonitors(
      enabled ? "enable_alerting" : "disable_alerting", uuids, bulk.organizationId, bulk.tenantId, onSuccess, onError),
    done: (what) => "Alerting " + (enabled ? "enabled" : "disabled") + " for " + what + "."
  });

  const bulkActions = [
    bulkAction({
      label: "Enable",
      targets: () => checked().filter((row) => row.definition_available).map((row) => row.id),
      apply: (ids, onSuccess, onError) => monitorsService.enableConnectDefinitions(
        ids, bulk.organizationId, bulk.tenantId, onSuccess, onError),
      done: (what) => what + " enabled."
    }),
    bulkAction({
      label: "Disable",
      question: "Really disable the selected monitors? They are no longer evaluated and raise no alerts.",
      targets: () => checked().filter((row) => row.monitor_uuid).map((row) => row.monitor_uuid),
      apply: (uuids, onSuccess, onError) => monitorsService.applyToMonitors(
        "disable", uuids, bulk.organizationId, bulk.tenantId, onSuccess, onError),
      done: (what) => what + " disabled."
    }),
    alertingAction(true),
    alertingAction(false)
  ];

  return (
    <React.Fragment>
      {canManage ?
        <div className="d-flex align-items-center mb-2">
          <FindingsBulkActions selectedCount={selection.selected.length} noun="monitor" actions={bulkActions} />

          <span className="ms-3"><strong>Total:</strong> {numeral(definitions.total).format("0,0")}</span>
        </div>
        : <p className="mb-2 mt-0">
          <strong>Total:</strong> {numeral(definitions.total).format("0,0")}
        </p>}

      <table className="table table-sm table-hover table-striped">
        <thead>
        <tr>
          {canManage ? <SelectAllRowsCell selection={selection} /> : null}
          <th style={{width: 25}}>&nbsp;</th>
          <th>Name {sorting("name")}</th>
          <th className="text-nowrap">Category {sorting("category")}</th>
          <th className="text-nowrap">Type {sorting("type")}</th>
          <th>Description</th>
          <th className="text-nowrap">Status {sorting("enabled")}</th>
          <th className="text-nowrap">Alerting {sorting("alerting_enabled")}</th>
          {canManage ? <th>&nbsp;</th> : null}
        </tr>
        </thead>
        <tbody>
        {rows.map((definition) => {
          return (
            <tr key={definition.row_key}>
              {canManage ? <SelectRowCell selection={selection} uuid={definition.row_key} /> : null}
              <td>{indicator(definition)}</td>
              <td className="text-break" style={{minWidth: 160, maxWidth: 360}}>
                <Link to={link(definition)}><bdi>{definition.name}</bdi></Link>
              </td>
              <td className="text-break" style={{maxWidth: 240}}>
                {definition.category ?
                  <React.Fragment>
                    <bdi>{definition.category}</bdi>{filter("category", definition.category)}
                  </React.Fragment>
                  : <span className="text-muted">None</span>}
              </td>
              <td>
                {monitorTypeIsKnown(definition.type) ?
                  <React.Fragment>
                    <MonitorType type={definition.type} />{filter("type", definition.type)}
                  </React.Fragment>
                  : <span className="text-muted">Unknown</span>}
              </td>
              <td className="text-break" style={{minWidth: 170}}>
                {definition.description ? truncate(definition.description, 200, true)
                  : <span className="text-muted">No description.</span>}
              </td>
              <td>
                {status(definition)}{statusFilter(definition)}
              </td>
              <td className="text-nowrap">
                <MonitorAlertingState enabled={definition.alerting_enabled} />
                {filter("alerting_enabled", definition.alerting_enabled ? "true" : "false")}
              </td>
              {canManage ?
                <td className="text-nowrap">
                  {definition.enabled || !definition.definition_available ? null : enableLink(definition)}
                </td> : null}
            </tr>
          )
        })}
        </tbody>
      </table>

      <Paginator itemCount={definitions.total} perPage={perPage} setPage={setPage} page={page} />
    </React.Fragment>
  )

}
