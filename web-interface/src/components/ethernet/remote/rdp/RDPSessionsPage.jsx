import React, {useContext, useEffect, useState} from "react";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import {Presets} from "../../../shared/timerange/TimeRange";
import RDPSessionsTable from "./RDPSessionsTable";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import {TapContext} from "../../../../App";
import {RDP_FILTER_FIELDS} from "./RDPFilterFields";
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
import RDPService from "../../../../services/ethernet/RDPService";
import RemoteActiveSessionsHistogram from "../shared/RemoteActiveSessionsHistogram";
import RemoteTopHistogram from "../shared/RemoteTopHistogram";

const rdpService = new RDPService();

const HISTOGRAMS = [
  [
    {
      name: "servers",
      title: "Top Servers",
      column: "Server",
      empty: "No RDP sessions recorded.",
      filter: {field: "server_address", valueSubField: "address"}
    },
    {
      name: "clients",
      title: "Top Clients",
      column: "Client",
      empty: "No RDP sessions recorded.",
      filter: {field: "client_address", valueSubField: "address"}
    }
  ],
  [
    {
      name: "securityprotocols",
      title: "Top Security Protocols",
      column: "Security Protocol",
      empty: "No security protocols recorded.",
      filter: {field: "security_protocol"}
    },
    {
      name: "cookies",
      title: "Top Cookies",
      column: "Cookie",
      empty: "No cookies recorded.",
      filter: {field: "cookie"}
    }
  ],
  [
    {
      name: "udptransports",
      title: "Top UDP Transports",
      column: "UDP Transport",
      empty: "No UDP transports recorded.",
      filter: {field: "udp_transport"}
    }
  ]
];

export default function RDPSessionsPage() {

  usePageTitle("RDP Sessions");

  const [organizationId, tenantId] = useSelectedTenant();

  const tapContext = useContext(TapContext);

  const [timeRange, setTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24);
  const [filters, setFilters] = useUrlFilters(RDP_FILTER_FIELDS);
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
                            activeRoute={ApiRoutes.ETHERNET.REMOTE.RDP.INDEX} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Filters"
                                       helpLink="https://go.nzyme.org/ethernet-rdp"
                                       timeRange={timeRange}
                                       setTimeRange={setTimeRange}
                                       refreshAction={() => setRevision(new Date())} />

                <Filters filters={filters}
                         setFilters={setFilters}
                         fields={RDP_FILTER_FIELDS}
                         monitorType="ETHERNET_RDP_SESSION"
                         onMonitorsReady={() => setMonitorsReady(true)}
                         onSaveAsMonitor={onSaveFiltersAsMonitor("ETHERNET_RDP_SESSION", organizationId, tenantId)} />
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

                  <RemoteActiveSessionsHistogram service={rdpService}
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
                    <div className={row.length === 1 ? "col-md-12" : "col-md-6"} key={histogram.name}>
                      <div className="card">
                        <div className="card-body">
                          <CardTitleWithControls title={histogram.title}
                                                 timeRange={timeRange}
                                                 refreshAction={() => setRevision(new Date())} />

                          <RemoteTopHistogram service={rdpService}
                                              name={histogram.name}
                                              title={histogram.column}
                                              filter={histogram.filter}
                                              fields={RDP_FILTER_FIELDS}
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

                  <RDPSessionsTable timeRange={timeRange}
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
