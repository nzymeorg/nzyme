import React, {useContext, useEffect, useState} from "react";
import {Link, useParams} from "react-router-dom";
import LoadingSpinner from "../../misc/LoadingSpinner";
import BluetoothService from "../../../services/BluetoothService";
import {TapContext} from "../../../App";
import ApiRoutes from "../../../util/ApiRoutes";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import {Presets} from "../../shared/timerange/TimeRange";
import MacAddressContextLine from "../../shared/context/macs/details/MacAddressContextLine";
import moment from "moment";
import BluetoothMacAddress from "../../shared/context/macs/BluetoothMacAddress";
import GroupedParameterList from "../../shared/GroupedParameterList";
import {transformTag, transformTransport} from "../BluetoothTools";
import TapBasedSignalStrengthTable from "../../shared/TapBasedSignalStrengthTable";
import {BluetoothDeviceSignalStrengthHistogram} from "./BluetoothDeviceSignalStrengthHistogram";
import {disableTapSelector, enableTapSelector} from "../../misc/TapSelector";
import usePageTitle from "../../../util/UsePageTitle";
import {useUrlTimeRange} from "../../shared/timerange/TimeRangeSelector";
import {useApplyTimeRange} from "../../shared/timerange/TimeRangeUrl";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import TrilaterationBuilding from "../../shared/floorplan/TrilaterationBuilding";

const btService = new BluetoothService();

export default function BluetoothDeviceDetailsPage() {

  const {macParam} = useParams();

  const [organizationId, tenantId] = useSelectedTenant();

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [device, setSelectedDevice] = useState(null);
  const [rssiHistogram, setRssiHistogram] = useState(null);
  const [tapRssis, setTapRssis] = useState(null);

  const [rssiHistogramTimerange, setRssiHistogramTimerange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24, "rssi");
  const [tapRssiTimerange, setTapRssiTimerange] = useUrlTimeRange(Presets.RELATIVE_MINUTES_15, "tap_rssi");

  const [revision, setRevision] = useState(new Date());

  const [trilaterationTimeRange, setTrilaterationTimeRange] = useUrlTimeRange(Presets.RELATIVE_MINUTES_15, "trilateration");
  const applyTrilaterationTimeRange = useApplyTimeRange(setTrilaterationTimeRange, "trilateration");
  const [trilaterationResult, setTrilaterationResult] = useState(null);
  const [trilaterationError, setTrilaterationError] = useState(null);
  const [trilaterationRevision, setTrilaterationRevision] = useState(0);

  usePageTitle(device ? `Bluetooth Device: ${device.device.mac.address}` : "Bluetooth Device Details");

  useEffect(() => {
    enableTapSelector(tapContext);

    return () => {
      disableTapSelector(tapContext);
    }
  }, [tapContext]);

  useEffect(() => {
    btService.findOneDevice(setSelectedDevice, organizationId, tenantId, macParam, selectedTaps);
    btService.getRssiHistogramOfDevice(setRssiHistogram, macParam, rssiHistogramTimerange, selectedTaps);
    btService.getRssiOfDeviceByTap(setTapRssis, macParam, tapRssiTimerange, selectedTaps);
  }, [macParam, rssiHistogramTimerange, tapRssiTimerange, revision, selectedTaps, organizationId, tenantId]);

  useEffect(() => {
    let current = true;
    setTrilaterationResult(null);
    btService.findDeviceLocation(macParam, null, null, trilaterationTimeRange,
        result => current && setTrilaterationResult(result), message => current && setTrilaterationError(message));

    return () => {
      current = false;
    };
  }, [macParam, selectedTaps, trilaterationRevision, trilaterationTimeRange]);

  const onTrilaterationRefresh = () => {
    setTrilaterationRevision(previous => previous + 1);
  };

  const deviceTags = () => {
    if (!device.tags || device.tags.length === 0) {
      return <div className="alert alert-info mt-2 mb-0">No device type was recognized.</div>
    }

    return (
        <table className="table table-sm table-hover table-striped mb-0">
          <thead>
          <tr>
            <th>Type</th>
            <th>First Seen</th>
            <th>Last Seen</th>
          </tr>
          </thead>
          <tbody>
          {device.tags.map((t) => {
            return (
                <tr key={t.tag}>
                  <td>{transformTag(t.tag)}</td>
                  <td>{moment(t.first_seen).format()}</td>
                  <td>{moment(t.last_seen).format()}</td>
                </tr>
            )
          })}
          </tbody>
        </table>
    )
  }

  if (!device) {
    return <LoadingSpinner />
  }

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item">Bluetooth</li>
                <li className="breadcrumb-item"><Link to={ApiRoutes.BLUETOOTH.DEVICES.INDEX}>Devices</Link></li>
                <li className="breadcrumb-item">{device.device.mac.address}</li>
                <li className="breadcrumb-item active" aria-current="page">Details</li>
              </ol>
            </nav>
          </div>

          <div className="col-12">
            <h1>
              Bluetooth Device &quot;{device.device.mac.address}&quot;
            </h1>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-6">
            <div className="row">
              <div className="col-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Device Information"
                                           fixedAppliedTimeRange={Presets.ALL_TIME}/>

                    <dl className="mb-0">
                      <dt>MAC Address</dt>
                      <dd>
                        <BluetoothMacAddress addressWithContext={device.device.mac}/>
                      </dd>
                      <dt>Transport</dt>
                      <dd>
                        <GroupedParameterList list={device.device.transports}
                                              valueTransform={(t) => transformTransport(t, true)}/>
                      </dd>
                      <dt>Bluetooth Vendor</dt>
                      <dd><GroupedParameterList list={device.device.companies}/></dd>
                      <dt>MAC OUI Vendor</dt>
                      <dd><GroupedParameterList list={device.device.ouis}/></dd>
                      <dt>Name:</dt>
                      <dd>
                        <GroupedParameterList list={device.device.names}/>
                      </dd>
                      <dt>Name &amp; Description (from Context)</dt>
                      <dd>
                        <MacAddressContextLine address={device.device.mac.address}
                                               context={device.device.mac.context}
                                               onChange={() => setRevision(new Date())} />
                      </dd>
                    </dl>
                  </div>
                </div>
              </div>
            </div>

            <div className="row mt-3">
              <div className="col-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Signal Strength by Tap"
                                           urlKey="tap_rssi"
                                           timeRange={tapRssiTimerange}
                                           setTimeRange={setTapRssiTimerange} />

                    <TapBasedSignalStrengthTable strengths={tapRssis} />
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div className="col-6">
            <div className="row">
              <div className="col-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Activity" fixedAppliedTimeRange={Presets.ALL_TIME}/>

                    <dl className="mb-0">
                      <dt>First Seen</dt>
                      <dd>
                        {moment(device.device.first_seen).format()}{' '}
                        <span className="text-muted">
                          (Note: This value is affected by data retention times.)
                        </span>
                      </dd>
                      <dt>Last Seen</dt>
                      <dd>{moment(device.device.last_seen).format()}</dd>
                    </dl>
                  </div>
                </div>
              </div>
            </div>

            <div className="row mt-3">
              <div className="col-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Device Types"
                                           helpLink="https://go.nzyme.org/bluetooth-device-types"
                                           fixedAppliedTimeRange={Presets.ALL_TIME}/>

                    {deviceTags()}
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Signal Strength"
                                       urlKey="rssi"
                                       timeRange={rssiHistogramTimerange}
                                       setTimeRange={setRssiHistogramTimerange} />

                <BluetoothDeviceSignalStrengthHistogram data={rssiHistogram}
                                                        urlKey="rssi"
                                                        timeRange={rssiHistogramTimerange}
                                                        setTimeRange={setRssiHistogramTimerange} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Physical Location / Trilateration"
                                       helpLink="https://go.nzyme.org/bluetooth-trilateration"
                                       urlKey="trilateration"
                                       timeRange={trilaterationTimeRange}
                                       setTimeRange={setTrilaterationTimeRange} />

                <TrilaterationBuilding data={trilaterationResult}
                                       source={macParam}
                                       error={trilaterationError}
                                       onRetry={onTrilaterationRefresh}
                                       onRefresh={onTrilaterationRefresh}
                                       timeRange={trilaterationTimeRange}
                                       setTimeRange={applyTrilaterationTimeRange} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}