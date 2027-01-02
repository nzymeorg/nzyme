import React, {useContext, useEffect, useState} from "react";
import numeral from "numeral";
import {UserContext} from "../../../App";
import {userHasPermission} from "../../../util/Tools";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import MonitorsService from "../../../services/MonitorsService";
import MonitorsTable from "./MonitorsTable";
import Filters from "../../shared/filtering/Filters";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import useUrlFilters from "../../shared/filtering/useUrlFilters";
import FindingsBulkActions from "../../ethernet/assets/identity/FindingsBulkActions";
import useRowSelection from "../../ethernet/assets/identity/useRowSelection";
import {requiredUserPermissionForSubsystemWriteAccess} from "./MonitorUserPermission";
import monitorBulkAction from "./monitorBulkAction";

const monitorsService = new MonitorsService();

const PER_PAGE = 25;

export default function MonitorsCard({subsystem, fields, description}) {

  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const canManage = userHasPermission(user, requiredUserPermissionForSubsystemWriteAccess(subsystem));

  const [filters, setFilters] = useUrlFilters(fields);
  const [orderColumn, setOrderColumn] = useState("name");
  const [orderDirection, setOrderDirection] = useState("ASC");

  const [monitors, setMonitors] = useState(null);
  const [page, setPage] = useState(1);
  const [revision, setRevision] = useState(new Date());

  const selection = useRowSelection(monitors ? monitors.monitors : []);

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

    setMonitors(null);
    monitorsService.findAllOfSubsystem(
      subsystem, "CUSTOM", organizationId, tenantId, filters, orderColumn, orderDirection, PER_PAGE,
      (page-1)*PER_PAGE,
      (found) => {
        if (!active) {
          return;
        }

        if (found.monitors.length === 0 && found.total > 0 && page > 1) {
          setPage(Math.ceil(found.total / PER_PAGE));
        } else {
          setMonitors(found);
        }
      }
    )

    return () => {
      active = false;
    }
  }, [subsystem, page, filters, orderColumn, orderDirection, organizationId, tenantId, revision])

  const bulkAction = (label, action, done, question = null, selectedLabel = undefined) => monitorBulkAction({
    label: label,
    selectedLabel: selectedLabel,
    question: question,
    selection: selection,
    targets: () => selection.selected,
    apply: (uuids, onSuccess, onError) => monitorsService.applyToMonitors(
      action, uuids, organizationId, tenantId, onSuccess, onError),
    done: done,
    onChanged: () => setRevision(new Date())
  });

  const bulkActions = [
    bulkAction("Enable", "enable", (what) => what + " enabled."),
    bulkAction("Disable", "disable", (what) => what + " disabled.",
      "Really disable the selected monitors? They are no longer evaluated and raise no alerts."),
    bulkAction("Enable Alerting", "enable_alerting", (what) => "Alerting enabled for " + what + ".", null,
      "Enable alerting for selected"),
    bulkAction("Disable Alerting", "disable_alerting", (what) => "Alerting disabled for " + what + ".", null,
      "Disable alerting for selected"),
    bulkAction("Delete", "delete", (what) => what + " deleted.", "Really delete the selected monitors?")
  ];

  const total = () => {
    if (!monitors) {
      return null;
    }

    if (!canManage || monitors.monitors.length === 0) {
      return <p><strong>Total:</strong> {numeral(monitors.total).format("0,0")}</p>
    }

    return (
      <div className="d-flex align-items-center mb-2">
        <FindingsBulkActions selectedCount={selection.selected.length} noun="monitor" actions={bulkActions} />

        <span className="ms-3"><strong>Total:</strong> {numeral(monitors.total).format("0,0")}</span>
      </div>
    )
  }

  return (
    <div className="card">
      <div className="card-body">
        <CardTitleWithControls title="Custom Monitors"
                               refreshAction={() => setRevision(new Date())} />

        <p className="text-muted">{description}</p>

        <div className="mb-3">
          <Filters filters={filters}
                   setFilters={applyFilters}
                   fields={fields}
                   onMonitorsReady={() => {}} />
        </div>

        {total()}

        <MonitorsTable monitors={monitors}
                       selection={canManage ? selection : undefined}
                       page={page}
                       setPage={setPage}
                       perPage={PER_PAGE}
                       showType={true}
                       showSource={false}
                       orderColumn={orderColumn}
                       setOrderColumn={applyOrderColumn}
                       orderDirection={orderDirection}
                       setOrderDirection={applyOrderDirection}
                       filterFields={fields}
                       filters={filters}
                       setFilters={applyFilters} />
      </div>
    </div>
  )

}
