import React, {useContext, useEffect, useState} from "react";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import {Presets} from "../../../shared/timerange/TimeRange";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import {TapContext} from "../../../../App";
import {SNMP_FILTER_FIELDS} from "./SNMPFilterFields";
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
import SNMPService from "../../../../services/ethernet/SNMPService";
import RemoteActiveSessionsHistogram from "../shared/RemoteActiveSessionsHistogram";
import RemoteTopHistogram from "../shared/RemoteTopHistogram";
import SNMPPairsTable from "./SNMPPairsTable";

const snmpService = new SNMPService();

const HISTOGRAMS = [
  [
    {
      name: "managers",
      title: "Top Managers",
      columns: ["Manager", "Agents", "Messages"],
      empty: "No SNMP messages recorded.",
      filter: {field: "manager_address", valueSubField: "address"}
    },
    {
      name: "agents",
      title: "Top Agents",
      columns: ["Agent", "Managers", "Messages"],
      empty: "No SNMP messages recorded.",
      filter: {field: "agent_address", valueSubField: "address"}
    }
  ],
  [
    {
      name: "versions",
      title: "Top Versions",
      columns: ["Version", "Pairs", "Messages"],
      empty: "No SNMP messages recorded.",
      filter: {field: "version"}
    },
    {
      name: "communities",
      title: "Top Communities",
      columns: ["Community", "Pairs", "Messages"],
      empty: "No messages of SNMP version 1 or 2c recorded.",
      filter: {field: "community"}
    }
  ],
  [
    {
      name: "usernames",
      title: "Top User Names",
      columns: ["User Name", "Pairs", "Messages"],
      empty: "No user names of SNMP version 3 recorded.",
      filter: {field: "user_name"}
    },
    {
      name: "securitylevels",
      title: "Top Security Levels",
      columns: ["Security Level", "Pairs", "Messages"],
      empty: "No messages of SNMP version 3 recorded.",
      filter: {field: "security_level"}
    }
  ]
];

export default function SNMPPage() {

  usePageTitle("SNMP");

  const [organizationId, tenantId] = useSelectedTenant();

  const tapContext = useContext(TapContext);

  const [timeRange, setTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24);
  const [filters, setFilters] = useUrlFilters(SNMP_FILTER_FIELDS);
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
                            activeRoute={ApiRoutes.ETHERNET.REMOTE.SNMP.INDEX} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Filters"
                                       helpLink="https://go.nzyme.org/ethernet-snmp"
                                       timeRange={timeRange}
                                       setTimeRange={setTimeRange}
                                       refreshAction={() => setRevision(new Date())} />

                <Filters filters={filters}
                         setFilters={setFilters}
                         fields={SNMP_FILTER_FIELDS}
                         monitorType="ETHERNET_SNMP_PAIR"
                         onMonitorsReady={() => setMonitorsReady(true)}
                         onSaveAsMonitor={onSaveFiltersAsMonitor("ETHERNET_SNMP_PAIR", organizationId, tenantId)} />
              </div>
            </div>
          </div>
        </div>

        <RenderConditionally render={monitorsReady}>
          <div className="row mt-3">
            <div className="col-md-12">
              <div className="card">
                <div className="card-body">
                  <CardTitleWithControls title="Messages"
                                         timeRange={timeRange}
                                         refreshAction={() => setRevision(new Date())} />

                  <RemoteActiveSessionsHistogram service={snmpService}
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

                          <RemoteTopHistogram service={snmpService}
                                              name={histogram.name}
                                              title={histogram.columns[0]}
                                              valueTitles={[histogram.columns[1], histogram.columns[2]]}
                                              filter={histogram.filter}
                                              fields={SNMP_FILTER_FIELDS}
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
                  <CardTitleWithControls title="Managers and Agents"
                                         helpLink="https://go.nzyme.org/ethernet-snmp-pairs"
                                         timeRange={timeRange}
                                         refreshAction={() => setRevision(new Date())} />

                  <SNMPPairsTable timeRange={timeRange}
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
