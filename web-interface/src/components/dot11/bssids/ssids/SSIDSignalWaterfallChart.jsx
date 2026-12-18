import React, {useContext, useEffect, useState} from "react";
import moment from "moment";
import {TapContext} from "../../../../App";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import Dot11Service from "../../../../services/Dot11Service";
import {singleTapSelected} from "../../../../util/Tools";
import numeral from "numeral";
import SignalTrackWaterfallChart from "./SignalTrackWaterfallChart";

const dot11Service = new Dot11Service();

function SSIDSignalWaterfallChart(props) {

  const HEIGHT = 450;

  const bssid = props.bssid;
  const ssid = props.ssid;
  const frequency = props.frequency;
  const timeRange = props.timeRange;
  const setConfiguredNetwork = props.setConfiguredNetwork;

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [waterfall, setWaterfall] = useState(null);
  const [monitoredNetwork, setMonitoredNetwork] = useState(null);

  useEffect(() => {
    setMonitoredNetwork(null);
  }, [bssid, ssid, frequency]);

  useEffect(() => {
    if (singleTapSelected(selectedTaps)) {
      setWaterfall(null);
      dot11Service.getSSIDOfBSSIDSignalWaterfall(bssid, ssid, frequency, timeRange, selectedTaps, (response) => {
        setWaterfall(response);
        setConfiguredNetwork(
            response.detector_configuration ? response.detector_configuration.monitored_network_uuid : null
        );
      }, monitoredNetwork);
    }
  }, [bssid, ssid, frequency, timeRange, selectedTaps, monitoredNetwork])

  if (!singleTapSelected(selectedTaps)) {
    return (
        <div className="alert alert-info mb-0">
          This chart appears only when a single tap is selected. Feeding data from multiple taps would not yield
          meaningful results.
        </div>
    )
  }

  if (!waterfall) {
    return <div style={{height: HEIGHT}}><LoadingSpinner /></div>
  }

  const configuration = waterfall.detector_configuration;
  const networks = configuration && configuration.monitored_networks ? configuration.monitored_networks : [];

  return (
      <React.Fragment>
        <SignalTrackWaterfallChart waterfall={waterfall} height={HEIGHT} />

        {waterfall.tracks_limited ?
            <p className="text-muted mt-2 mb-0">
              Limited to {numeral(waterfall.track_limit).format("0,0")} signal tracks.
            </p> : null}

        {networks.length > 1 ?
            <div className="mt-2">
              <label htmlFor="signal-track-monitored-network" className="form-label">
                Signal Track Monitor of Monitored Network
              </label>
              <select id="signal-track-monitored-network"
                      className="form-select form-select-sm w-auto"
                      value={configuration.monitored_network_uuid}
                      onChange={(e) => setMonitoredNetwork(e.target.value)}>
                {networks.map((network) => {
                  return (
                      <option key={network.uuid} value={network.uuid}>
                        {network.ssid}, created {moment(network.created_at).format("YYYY-MM-DD HH:mm")}
                      </option>
                  )
                })}
              </select>
            </div> : null}
      </React.Fragment>
  )

}

export default SSIDSignalWaterfallChart;
