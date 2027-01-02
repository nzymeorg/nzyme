import React from "react";
import SectionMenuBar from "../../shared/SectionMenuBar";
import ApiRoutes from "../../../util/ApiRoutes";
import {ETHERNET_MONITORING_MENU_ITEMS} from "./EthernetMonitoringMenuItems";
import usePageTitle from "../../../util/UsePageTitle";
import {ETHERNET_MONITORS_FILTER_FIELDS} from "./EthernetMonitorsFilterFields";
import PageActions from "../../shared/PageActions";
import MonitorsCard from "../../monitors/shared/MonitorsCard";
import ConnectMonitorsCard from "../../monitors/connect/ConnectMonitorsCard";

export default function EthernetMonitorsPage() {

  usePageTitle("Ethernet Monitors");

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-10">
          <SectionMenuBar items={ETHERNET_MONITORING_MENU_ITEMS}
                          activeRoute={ApiRoutes.ETHERNET.MONITORING.MONITORS.INDEX}/>
        </div>

        <div className="col-md-2">
          <span className="float-end"><PageActions help="https://go.nzyme.org/ethernet-monitors" /></span>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <MonitorsCard subsystem="ETHERNET"
                        fields={ETHERNET_MONITORS_FILTER_FIELDS}
                        description="Custom monitors are created by saving a filter on any Ethernet search page." />
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <ConnectMonitorsCard subsystem="ETHERNET" />
        </div>
      </div>
    </React.Fragment>
  )

}
