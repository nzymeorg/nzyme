import React from 'react';
import usePageTitle from "../../../util/UsePageTitle";
import SectionMenuBar from "../../shared/SectionMenuBar";
import {MONITORING_MENU_ITEMS} from "./Dot11MonitoringMenuItems";
import ApiRoutes from "../../../util/ApiRoutes";
import PageActions from "../../shared/PageActions";
import {FILTER_TYPE} from "../../shared/filtering/Filters";
import {monitorsFilterFields} from "../../monitors/shared/MonitorsFilterFields";
import MonitorsCard from "../../monitors/shared/MonitorsCard";
import ConnectMonitorsCard from "../../monitors/connect/ConnectMonitorsCard";

const FILTER_FIELDS = monitorsFilterFields(FILTER_TYPE.DOT11_MONITOR_TYPE);

export default function Dot11MonitorsPage() {

  usePageTitle("WiFi Monitors");

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-10">
          <SectionMenuBar items={MONITORING_MENU_ITEMS}
                          activeRoute={ApiRoutes.DOT11.MONITORING.MONITORS.INDEX}/>
        </div>

        <div className="col-md-2">
          <span className="float-end"><PageActions help="https://go.nzyme.org/wifi-monitors" /></span>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <MonitorsCard subsystem="DOT11"
                        fields={FILTER_FIELDS}
                        description="Custom monitors are created by saving a filter on any WiFi search page." />
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <ConnectMonitorsCard subsystem="DOT11" />
        </div>
      </div>
    </React.Fragment>
  )

}
