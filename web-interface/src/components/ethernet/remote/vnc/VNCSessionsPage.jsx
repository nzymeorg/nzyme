import React, {useContext, useEffect, useState} from "react";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import {Presets} from "../../../shared/timerange/TimeRange";
import VNCSessionsTable from "./VNCSessionsTable";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import {TapContext} from "../../../../App";
import {VNC_FILTER_FIELDS} from "./VNCFilterFields";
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
import VNCService from "../../../../services/ethernet/VNCService";
import RemoteActiveSessionsHistogram from "../shared/RemoteActiveSessionsHistogram";
import RemoteTopHistogram from "../shared/RemoteTopHistogram";

const vncService = new VNCService();

const HISTOGRAMS = [
  [
    {
      name: "servers",
      title: "Top Servers",
      column: "Server",
      empty: "No VNC sessions recorded.",
      filter: {field: "server_address", valueSubField: "address"}
    },
    {
      name: "clients",
      title: "Top Clients",
      column: "Client",
      empty: "No VNC sessions recorded.",
      filter: {field: "client_address", valueSubField: "address"}
    }
  ],
  [
    {
      name: "securitytypes",
      title: "Top Security Types",
      column: "Security Type",
      empty: "No security types recorded.",
      filter: {field: "security_type"}
    },
    {
      name: "desktopnames",
      title: "Top Desktop Names",
      column: "Desktop Name",
      empty: "No desktop names recorded.",
      filter: {field: "desktop_name"}
    }
  ]
];

export default function VNCSessionsPage() {

  usePageTitle("VNC Sessions");

  const [organizationId, tenantId] = useSelectedTenant();

  const tapContext = useContext(TapContext);

  const [timeRange, setTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24);
  const [filters, setFilters] = useUrlFilters(VNC_FILTER_FIELDS);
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
                            activeRoute={ApiRoutes.ETHERNET.REMOTE.VNC.INDEX} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Filters"
                                       helpLink="https://go.nzyme.org/ethernet-vnc"
                                       timeRange={timeRange}
                                       setTimeRange={setTimeRange}
                                       refreshAction={() => setRevision(new Date())} />

                <Filters filters={filters}
                         setFilters={setFilters}
                         fields={VNC_FILTER_FIELDS}
                         monitorType="ETHERNET_VNC_SESSION"
                         onMonitorsReady={() => setMonitorsReady(true)}
                         onSaveAsMonitor={onSaveFiltersAsMonitor("ETHERNET_VNC_SESSION", organizationId, tenantId)} />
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

                  <RemoteActiveSessionsHistogram service={vncService}
                                                 timeRange={timeRange}
                                                 setTimeRange={setTimeRange}
                                                 filters={filters}
                                                 revision={revision} />
                </div>
              </div>
            </div>
          </div>

          {HISTOGRAMS.map((row, i) => (
              <div className="row mt-3" key={i}>
                {row.map((histogram) => (
                    <div className="col-md-6" key={histogram.name}>
                      <div className="card">
                        <div className="card-body">
                          <CardTitleWithControls title={histogram.title}
                                                 timeRange={timeRange}
                                                 refreshAction={() => setRevision(new Date())} />

                          <RemoteTopHistogram service={vncService}
                                              name={histogram.name}
                                              title={histogram.column}
                                              filter={histogram.filter}
                                              fields={VNC_FILTER_FIELDS}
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

                  <VNCSessionsTable timeRange={timeRange}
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
