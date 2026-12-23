import React, {useContext, useEffect, useState} from "react";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import {Presets} from "../../../shared/timerange/TimeRange";
import RemoteAccessSessionsTable from "./RemoteAccessSessionsTable";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import {TapContext} from "../../../../App";
import Filters from "../../../shared/filtering/Filters";
import useUrlFilters from "../../../shared/filtering/useUrlFilters";
import {REMOTE_ACCESS_MENU_ITEMS} from "../RemoteAccessMenuItems";
import ApiRoutes from "../../../../util/ApiRoutes";
import SectionMenuBar from "../../../shared/SectionMenuBar";
import usePageTitle from "../../../../util/UsePageTitle";
import {useUrlTimeRange} from "../../../shared/timerange/TimeRangeSelector";
import onSaveFiltersAsMonitor from "../../../shared/filtering/monitors/SaveMonitorCallback";
import RenderConditionally from "../../../misc/RenderConditionally";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import RemoteActiveSessionsHistogram from "../shared/RemoteActiveSessionsHistogram";
import RemoteTopHistogram from "../shared/RemoteTopHistogram";

const histograms = (protocol) => {
  const all = [
    {
      name: "servers",
      title: "Top Servers",
      column: "Server",
      empty: "No " + protocol.title + " sessions recorded.",
      filter: {field: "server_address", valueSubField: "address"}
    },
    {
      name: "clients",
      title: "Top Clients",
      column: "Client",
      empty: "No " + protocol.title + " sessions recorded.",
      filter: {field: "client_address", valueSubField: "address"}
    }
  ];

  protocol.fields.filter((field) => field.top).forEach((field) => {
    all.push({
      name: "fields/" + field.name,
      title: field.top,
      column: field.title,
      empty: "No values recorded.",
      filter: {field: field.name}
    });
  });

  const rows = [];
  for (let i = 0; i < all.length; i += 2) {
    rows.push(all.slice(i, i + 2));
  }

  return rows;
}

export default function RemoteAccessSessionsPage({protocol}) {

  usePageTitle(protocol.title + " Sessions");

  const [organizationId, tenantId] = useSelectedTenant();

  const tapContext = useContext(TapContext);

  const [timeRange, setTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24);
  const [filters, setFilters] = useUrlFilters(protocol.filterFields);
  const [monitorsReady, setMonitorsReady] = useState(false);

  const [revision, setRevision] = useState(new Date());

  useEffect(() => {
    enableTapSelector(tapContext);

    return () => {
      disableTapSelector(tapContext);
    }
  }, [tapContext]);

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <SectionMenuBar items={REMOTE_ACCESS_MENU_ITEMS}
                            activeRoute={ApiRoutes.ETHERNET.REMOTE.PROTOCOL.INDEX(protocol.id)} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Filters"
                                       helpLink={"https://go.nzyme.org/ethernet-" + protocol.id}
                                       timeRange={timeRange}
                                       setTimeRange={setTimeRange}
                                       refreshAction={() => setRevision(new Date())} />

                <Filters filters={filters}
                         setFilters={setFilters}
                         fields={protocol.filterFields}
                         monitorType={protocol.monitorType}
                         onMonitorsReady={() => setMonitorsReady(true)}
                         onSaveAsMonitor={onSaveFiltersAsMonitor(protocol.monitorType, organizationId, tenantId)} />
              </div>
            </div>
          </div>
        </div>

        <RenderConditionally render={monitorsReady}>
          <div className="row mt-3">
            <div className="col-md-12">
              <div className="card">
                <div className="card-body">
                  <CardTitleWithControls title="Active Sessions"
                                         timeRange={timeRange}
                                         refreshAction={() => setRevision(new Date())} />

                  <RemoteActiveSessionsHistogram service={protocol.service}
                                                 timeRange={timeRange}
                                                 setTimeRange={setTimeRange}
                                                 filters={filters}
                                                 revision={revision} />
                </div>
              </div>
            </div>
          </div>

          {histograms(protocol).map((row, i) => (
              <div className="row mt-3" key={i}>
                {row.map((histogram) => (
                    <div className={row.length === 1 ? "col-md-12" : "col-md-6"} key={histogram.name}>
                      <div className="card">
                        <div className="card-body">
                          <CardTitleWithControls title={histogram.title}
                                                 timeRange={timeRange}
                                                 refreshAction={() => setRevision(new Date())} />

                          <RemoteTopHistogram service={protocol.service}
                                              name={histogram.name}
                                              title={histogram.column}
                                              filter={histogram.filter}
                                              fields={protocol.filterFields}
                                              emptyMessage={histogram.empty}
                                              timeRange={timeRange}
                                              filters={filters}
                                              setFilters={setFilters}
                                              revision={revision} />
                        </div>
                      </div>
                    </div>
                ))}
              </div>
          ))}

          <div className="row mt-3">
            <div className="col-md-12">
              <div className="card">
                <div className="card-body">
                  <CardTitleWithControls title="All Sessions"
                                         timeRange={timeRange}
                                         refreshAction={() => setRevision(new Date())} />

                  <RemoteAccessSessionsTable protocol={protocol}
                                             timeRange={timeRange}
                                             filters={filters}
                                             setFilters={setFilters}
                                             revision={revision} />
                </div>
              </div>
            </div>
          </div>
        </RenderConditionally>
      </React.Fragment>
  )

}
