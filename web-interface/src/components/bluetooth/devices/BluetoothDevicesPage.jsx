import React, {useState} from 'react';
import {Presets} from "../../shared/timerange/TimeRange";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import BluetoothDevicesTable from "./BluetoothDevicesTable";
import usePageTitle from "../../../util/UsePageTitle";
import {useUrlTimeRange} from "../../shared/timerange/TimeRangeSelector";
import useUrlFilters from "../../shared/filtering/useUrlFilters";
import Filters from "../../shared/filtering/Filters";
import {BLUETOOTH_DEVICES_FILTER_FIELDS} from "../BluetoothDevicesFilterFields";
import BluetoothDeviceCountHistogram from "./BluetoothDeviceCountHistogram";
import BluetoothDeviceManufacturersHistogram from "./BluetoothDeviceManufacturersHistogram";
import BluetoothDeviceOuisHistogram from "./BluetoothDeviceOuisHistogram";
import onSaveFiltersAsMonitor from "../../shared/filtering/monitors/SaveMonitorCallback";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";


export default function BluetoothDevicesPage() {

  usePageTitle("Bluetooth Devices");

  const [organizationId, tenantId] = useSelectedTenant();

  const [timeRange, setTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24);

  const [revision, setRevision] = useState(new Date());

  const [filters, setFilters] = useUrlFilters(BLUETOOTH_DEVICES_FILTER_FIELDS);
  const [monitorsReady, setMonitorsReady] = useState(false);

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Filters"
                                       helpLink="https://go.nzyme.org/bluetooth-device-types"
                                       timeRange={timeRange}
                                       setTimeRange={setTimeRange}
                                       refreshAction={() => setRevision(new Date())} />

                <Filters filters={filters}
                         setFilters={setFilters}
                         fields={BLUETOOTH_DEVICES_FILTER_FIELDS}
                         monitorType="BLUETOOTH_DEVICE"
                         onMonitorsReady={() => setMonitorsReady(true)}
                         onSaveAsMonitor={onSaveFiltersAsMonitor("BLUETOOTH_DEVICE", organizationId, tenantId)} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Active Devices"
                                       timeRange={timeRange}
                                       refreshAction={() => setRevision(new Date())} />

                <BluetoothDeviceCountHistogram timeRange={timeRange}
                                               setTimeRange={setTimeRange}
                                               filters={filters}
                                               monitorsReady={monitorsReady}
                                               revision={revision} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Device Manufacturers"
                                       timeRange={timeRange}
                                       refreshAction={() => setRevision(new Date())} />

                <BluetoothDeviceManufacturersHistogram timeRange={timeRange}
                                                       setFilters={setFilters}
                                                       filters={filters}
                                                       monitorsReady={monitorsReady}
                                                       revision={revision} />
              </div>
            </div>
          </div>

          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Device OUIs"
                                       timeRange={timeRange}
                                       refreshAction={() => setRevision(new Date())} />

                <BluetoothDeviceOuisHistogram timeRange={timeRange}
                                              setFilters={setFilters}
                                              filters={filters}
                                              monitorsReady={monitorsReady}
                                              revision={revision} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Devices"
                                       timeRange={timeRange}
                                       refreshAction={() => setRevision(new Date())} />

                <BluetoothDevicesTable timeRange={timeRange}
                                       filters={filters}
                                       setFilters={setFilters}
                                       monitorsReady={monitorsReady}
                                       revision={revision} />
              </div>
            </div>
          </div>
        </div>

      </React.Fragment>
)

}