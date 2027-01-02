import React, {useContext, useEffect, useState} from "react";
import numeral from "numeral";
import {toast} from "react-toastify";
import {UserContext} from "../../../App";
import {filtersApplied, userHasPermission} from "../../../util/Tools";
import MonitorsService from "../../../services/MonitorsService";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import Filters, {FILTER_TYPE} from "../../shared/filtering/Filters";
import useUrlFilters from "../../shared/filtering/useUrlFilters";
import LoadingSpinner from "../../misc/LoadingSpinner";
import {connectMonitorsFilterFields} from "../shared/MonitorsFilterFields";
import {CONNECT_MONITORS_HELP_LINKS} from "../shared/MonitorNavigation";
import {requiredUserPermissionForSubsystemWriteAccess} from "../shared/MonitorUserPermission";
import {notFound, refusalMessage} from "../shared/MonitorFormat";
import ConnectMonitorsTable from "./ConnectMonitorsTable";

const monitorsService = new MonitorsService();

const PER_PAGE = 25;
const URL_PARAMETER = "connect_filters";

const FIELDS = {
  ETHERNET: connectMonitorsFilterFields(FILTER_TYPE.ETHERNET_MONITOR_TYPE),
  DOT11: connectMonitorsFilterFields(FILTER_TYPE.DOT11_MONITOR_TYPE),
  BLUETOOTH: connectMonitorsFilterFields(FILTER_TYPE.BLUETOOTH_MONITOR_TYPE)
}

export default function ConnectMonitorsCard({subsystem}) {

  const fields = FIELDS[subsystem];

  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const canManage = userHasPermission(user, requiredUserPermissionForSubsystemWriteAccess(subsystem));

  const [filters, setFilters] = useUrlFilters(fields, null, URL_PARAMETER);
  const [orderColumn, setOrderColumn] = useState("name");
  const [orderDirection, setOrderDirection] = useState("ASC");

  const [definitions, setDefinitions] = useState(null);
  const [status, setStatus] = useState(null);
  const [failed, setFailed] = useState(false);
  const [enabling, setEnabling] = useState(null);
  const [revision, setRevision] = useState(new Date());

  const listed = JSON.stringify([filters, orderColumn, orderDirection, organizationId, tenantId]);
  const [paging, setPaging] = useState({listed: listed, page: 1});
  const page = paging.listed === listed ? paging.page : 1;
  const setPage = (p) => setPaging({listed: listed, page: p});

  useEffect(() => {
    const request = new AbortController();

    setDefinitions(null);
    setFailed(false);
    monitorsService.findConnectDefinitions(subsystem, organizationId, tenantId, filters, orderColumn, orderDirection,
      PER_PAGE, (page - 1) * PER_PAGE, (response) => {
        setStatus(response);

        if (response.definitions.length === 0 && response.total > 0 && page > 1) {
          setPage(Math.ceil(response.total / PER_PAGE));
        } else {
          setDefinitions(response);
        }
      }, () => setFailed(true), request.signal);

    return () => request.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [subsystem, organizationId, tenantId, filters, orderColumn, orderDirection, page, revision]);

  const onEnable = (definition) => {
    if (enabling) {
      return;
    }

    setEnabling(definition.id);
    monitorsService.enableConnectDefinition(definition.id, organizationId, tenantId, () => {
      toast.success("Monitor enabled.");
      setEnabling(null);
      setRevision(new Date());
    }, (error) => {
      toast.error(notFound(error) ? "Nzyme Connect does not provide this monitor."
        : refusalMessage(error, "The monitor could not be enabled."));
      setEnabling(null);
      setRevision(new Date());
    });
  }

  const content = () => {
    if (failed && !status) {
      return <div className="alert alert-warning mb-0">The monitors from Nzyme Connect could not be loaded.</div>
    }

    if (!status) {
      return <LoadingSpinner />
    }

    // Monitors that were enabled earlier stay listed while Nzyme Connect provides nothing.
    const listed = status.loaded || status.total > 0 || filtersApplied(filters);

    const connectLink = <a href="https://connect.nzyme.org/" target="_blank" rel="noreferrer">Nzyme Connect</a>;

    const notLoaded = () => {
      if (!status.connect_enabled && listed) {
        return (
          <div className="alert alert-warning">
            {connectLink} is not set up for this Nzyme cluster. Monitors that were enabled while it was set up stay
            in this list. They are not evaluated and raise no alerts until Nzyme Connect is set up again.
          </div>
        )
      }

      return (
        <div className={"alert alert-info " + (listed ? "" : "mb-0")}>
          {status.connect_enabled ?
            "No monitors were loaded from Nzyme Connect. "
            + (user.is_superadmin ? "The data type may be disabled in Connect. " : "")
            + "Nzyme asks Connect for monitors once per hour."
            : <React.Fragment>
              No monitors are available. They are provided by {connectLink}, which is not set up for this Nzyme
              cluster.
            </React.Fragment>}
        </div>
      )
    };

    if (!listed) {
      return notLoaded();
    }

    const unusable = status.unusable_definitions;
    const needNewerVersion = status.unsupported_definitions;

    return (
      <React.Fragment>
        {status.loaded ?
          <p className="text-muted">
            Nzyme Connect provides these monitors. A monitor does nothing until it is enabled. An enabled monitor
            follows the changes that Nzyme Connect makes to it.
          </p> : notLoaded()}

        {needNewerVersion > 0 ?
          <p>
            {numeral(needNewerVersion).format("0,0")} of these monitors{" "}
            {needNewerVersion === 1 ? "needs" : "need"} a newer version of Nzyme. The status in the list says which.
            A monitor that is not enabled cannot be enabled until Nzyme was upgraded. A monitor that is enabled keeps
            running with the filters it last received.
          </p> : null}

        {unusable > 0 ?
          <p>
            {numeral(unusable).format("0,0")} of the provided monitors{" "}
            {unusable === 1 ? "is invalid. It is not listed." : "are invalid. They are not listed."}
          </p> : null}

        <div className="mb-3">
          <Filters filters={filters}
                   setFilters={setFilters}
                   fields={fields}
                   urlParameter={URL_PARAMETER}
                   onMonitorsReady={() => {}} />
        </div>

        <ConnectMonitorsTable definitions={definitions}
                              connectEnabled={status.connect_enabled}
                              failed={failed}
                              filters={filters}
                              fields={fields}
                              canManage={canManage}
                              bulk={{organizationId: organizationId, tenantId: tenantId,
                                onChanged: () => setRevision(new Date())}}
                              enabling={enabling}
                              onEnable={onEnable}
                              page={page}
                              setPage={setPage}
                              perPage={PER_PAGE}
                              orderColumn={orderColumn}
                              setOrderColumn={setOrderColumn}
                              orderDirection={orderDirection}
                              setOrderDirection={setOrderDirection}
                              setFilters={setFilters} />
      </React.Fragment>
    )
  }

  return (
    <div className="card">
      <div className="card-body">
        <CardTitleWithControls title="Monitors from Nzyme Connect"
                               helpLink={CONNECT_MONITORS_HELP_LINKS.MONITORS}
                               refreshAction={() => setRevision(new Date())} />

        {content()}
      </div>
    </div>
  )

}
