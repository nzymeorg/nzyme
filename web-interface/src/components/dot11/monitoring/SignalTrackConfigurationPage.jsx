import React, {useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import Dot11Service from "../../../services/Dot11Service";
import ApiRoutes from "../../../util/ApiRoutes";
import LoadingSpinner from "../../misc/LoadingSpinner";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import SignalTrackSimulator from "./SignalTrackSimulator";
import SignalTrackConfigurationFields, {
  parseSignalTrackConfiguration,
  signalTrackConfigurationValid
} from "./SignalTrackConfigurationFields";
import {toast} from "react-toastify";
import usePageTitle from "../../../util/UsePageTitle";
import PageActions from "../../shared/PageActions";

const dot11Service = new Dot11Service();

function SignalTrackConfigurationPage() {

  const { uuid } = useParams();

  const [ssid, setSSID] = useState(null);
  const [configuration, setConfiguration] = useState(null);

  const [simulatedConfiguration, setSimulatedConfiguration] = useState(null);
  const [revision, setRevision] = useState(0);
  const [redirect, setRedirect] = useState(false);

  usePageTitle(ssid ? `Signal Track Monitor: ${ssid.ssid}` : "Signal Track Monitor Configuration");

  useEffect(() => {
    let active = true;

    dot11Service.findMonitoredSSID(uuid, (found) => {
      if (active) {
        setSSID(found);
        setConfiguration({
          frame_threshold: found.signal_track_configuration.frame_threshold,
          gap_threshold: found.signal_track_configuration.gap_threshold,
          minimum_duration: found.signal_track_configuration.minimum_duration
        });
      }
    }, () => {});

    return () => {
      active = false;
    }
  }, [uuid]);

  const onSimulate = (e) => {
    e.preventDefault();

    setSimulatedConfiguration(parseSignalTrackConfiguration(configuration));
    setRevision((previous) => previous + 1);
  }

  const onSubmit = (e) => {
    e.preventDefault();

    dot11Service.setSignalTrackMonitorConfiguration(uuid, parseSignalTrackConfiguration(configuration), () => {
      toast.success("Configuration updated.");
      setRedirect(true);
    })
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.DOT11.MONITORING.SSID_DETAILS(uuid)} />
  }

  if (!ssid || !configuration) {
    return <LoadingSpinner />
  }

  const valid = signalTrackConfigurationValid(configuration);

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-7">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.OVERVIEW}>WiFi</Link></li>
                <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.MONITORING.INDEX}>Monitoring</Link></li>
                <li className="breadcrumb-item">Monitored Networks</li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.DOT11.MONITORING.SSID_DETAILS(ssid.uuid)}>{ssid.ssid}</Link>
                </li>
                <li className="breadcrumb-item active" aria-current="page">Signal Track Monitor</li>
              </ol>
            </nav>
          </div>
          <div className="col-md-5">
            <span className="float-end">
              <PageActions back={ApiRoutes.DOT11.MONITORING.SSID_DETAILS(uuid)} />
            </span>
          </div>
        </div>

        <div className="col-md-12">
          <h1>
            Signal Track Monitor
          </h1>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Configure Signal Track Monitor"
                                       helpLink="https://go.nzyme.org/wifi-network-monitoring-signal-tracks-configuration" />

                <p>Applies to all expected BSSIDs, channels and taps of the network.</p>

                <SignalTrackConfigurationFields configuration={configuration}
                                                onChange={setConfiguration}
                                                defaults={ssid.signal_track_configuration} />

                <button className="btn btn-secondary" onClick={onSimulate} disabled={!valid}>
                  Simulate
                </button>{' '}

                <button className="btn btn-primary" onClick={onSubmit} disabled={!valid}>
                  Save Configuration
                </button>
              </div>
            </div>
          </div>
        </div>

        <SignalTrackSimulator uuid={uuid} ssid={ssid.ssid} configuration={simulatedConfiguration} revision={revision} />
      </React.Fragment>
  )

}

export default SignalTrackConfigurationPage;
