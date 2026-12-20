import React, {useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import Dot11Service from "../../../services/Dot11Service";
import ApiRoutes from "../../../util/ApiRoutes";
import LoadingSpinner from "../../misc/LoadingSpinner";
import SimilarSSIDSimulator from "./SimilarSSIDSimulator";
import AllowedSimilarSSIDs from "./AllowedSimilarSSIDs";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import {toast} from "react-toastify";
import usePageTitle from "../../../util/UsePageTitle";
import PageActions from "../../shared/PageActions";

const dot11Service = new Dot11Service();

function SimilarSSIDConfigurationPage() {

  const { uuid } = useParams();

  const [ssid, setSSID] = useState(null);

  const [threshold, setThreshold] = useState(0);

  const [revision, setRevision] = useState(0);
  const [redirect, setRedirect] = useState(false);

  usePageTitle(ssid ? `Similar SSID Monitor: ${ssid.ssid}` : "Similar SSID Monitor Configuration");

  const [allowedRevision, setAllowedRevision] = useState(0);

  useEffect(() => {
    let active = true;

    dot11Service.findMonitoredSSID(uuid, (found) => {
      if (active) {
        setSSID(found);
      }
    }, () => {});

    return () => {
      active = false;
    }
  }, [uuid, allowedRevision]);

  // Reloading the network after a change of the allowed SSIDs must not reset a threshold that is being edited.
  useEffect(() => {
    if (ssid) {
      setThreshold(ssid.similar_looking_ssid_threshold);
    }
  }, [ssid ? ssid.uuid : null]);

  const onSubmit = () => {
    dot11Service.setSimilarSSIDMonitorConfiguration(uuid, threshold, () => {
      toast.success("Configuration updated.");
      setRedirect(true);
    })
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.DOT11.MONITORING.SSID_DETAILS(uuid)} />
  }

  if (!ssid) {
    return <LoadingSpinner />
  }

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
                <li className="breadcrumb-item active" aria-current="page">Similar SSID Monitor</li>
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
            Similar SSID Monitor
          </h1>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Configure Similar SSID Monitor"
                                       helpLink="https://go.nzyme.org/wifi-network-monitoring-similar-ssids" />

                <label htmlFor="threshold" className="form-label">Threshold</label>
                <div className="input-group mb-3" style={{width: 110}}>
                  <input type="number"
                         className="form-control"
                         id="threshold"
                         value={threshold}
                         min={0}
                         max={100}
                         onChange={(e) => setThreshold(e.target.value)}/>
                  <span className="input-group-text">%</span>
                </div>

                <button className="btn btn-secondary" onClick={(e) => {e.preventDefault(); setRevision(revision => revision+1)}}>
                  Simulate
                </button>{' '}

                <button className="btn btn-primary" onClick={onSubmit}>
                  Save Configuration
                </button>
              </div>
            </div>
          </div>
        </div>

        <AllowedSimilarSSIDs uuid={uuid}
                             allowedSsids={ssid.allowed_similar_ssids ? ssid.allowed_similar_ssids : []}
                             onChange={() => {
                               setAllowedRevision((previous) => previous + 1);
                               setRevision((previous) => previous > 0 ? previous + 1 : previous);
                             }} />

        <SimilarSSIDSimulator threshold={threshold} uuid={uuid} revision={revision} />
      </React.Fragment>
  )

}

export default SimilarSSIDConfigurationPage;