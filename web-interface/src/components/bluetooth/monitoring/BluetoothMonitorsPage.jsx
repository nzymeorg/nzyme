import React from "react";
import SectionMenuBar from "../../shared/SectionMenuBar";
import ApiRoutes from "../../../util/ApiRoutes";
import {BLUETOOTH_MONITORING_MENU_ITEMS} from "./BluetoothMonitoringMenuItems";
import usePageTitle from "../../../util/UsePageTitle";
import PageActions from "../../shared/PageActions";
import {FILTER_TYPE} from "../../shared/filtering/Filters";
import {monitorsFilterFields} from "../../monitors/shared/MonitorsFilterFields";
import MonitorsCard from "../../monitors/shared/MonitorsCard";
import ConnectMonitorsCard from "../../monitors/connect/ConnectMonitorsCard";

const FILTER_FIELDS = monitorsFilterFields(FILTER_TYPE.BLUETOOTH_MONITOR_TYPE);

export default function BluetoothMonitorsPage() {

  usePageTitle("Bluetooth Monitors");

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-10">
          <SectionMenuBar items={BLUETOOTH_MONITORING_MENU_ITEMS}
                          activeRoute={ApiRoutes.BLUETOOTH.MONITORING.MONITORS.INDEX}/>
        </div>

        <div className="col-md-2">
          <span className="float-end"><PageActions help="https://go.nzyme.org/bluetooth-monitors" /></span>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <MonitorsCard subsystem="BLUETOOTH"
                        fields={FILTER_FIELDS}
                        description="Custom monitors are created by saving a filter on any Bluetooth search page." />
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <ConnectMonitorsCard subsystem="BLUETOOTH" />
        </div>
      </div>
    </React.Fragment>
  )

}
