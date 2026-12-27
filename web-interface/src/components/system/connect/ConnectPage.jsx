import React, {useEffect, useState} from "react";
import ConfigurationValue from "../../configuration/ConfigurationValue";
import ConfigurationModal from "../../configuration/modal/ConfigurationModal";
import EncryptedConfigurationValue from "../../configuration/EncryptedConfigurationValue";
import LoadingSpinner from "../../misc/LoadingSpinner";
import ConnectService from "../../../services/ConnectService";
import ConnectStatus from "./ConnectStatus";
import ProvidedData from "./ProvidedData";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import usePageTitle from "../../../util/UsePageTitle";
import PageActions from "../../shared/PageActions";
import LoadError from "../../shared/LoadError";

const connectService = new ConnectService();

const STATUS_REFRESH_SECONDS = 5;

export default function ConnectPage() {

  usePageTitle("Nzyme Connect");

  const [configuration, setConfiguration] = useState(null)
  const [localRevision, setLocalRevision] = useState(0)

  const [status, setStatus] = useState(null);
  const [statusError, setStatusError] = useState(null);

  useEffect(() => {
    const controller = new AbortController();
    let timer = null;

    // The next request is scheduled when this one was answered, so that slow answers cannot pile up.
    const loadStatus = () => connectService.getStatus((status) => {
      setStatus(status);
      setStatusError(null);
      timer = setTimeout(loadStatus, STATUS_REFRESH_SECONDS*1000);
    }, (error) => {
      setStatusError(error);

      const notAllowed = error.response && (error.response.status === 401 || error.response.status === 403);
      if (!notAllowed) {
        timer = setTimeout(loadStatus, STATUS_REFRESH_SECONDS*1000);
      }
    }, controller.signal);

    connectService.getConfiguration(setConfiguration)
    loadStatus();

    return () => {
      controller.abort();
      clearTimeout(timer);
    }
  }, [localRevision])

  if (!status && statusError) {
    return <LoadError error={statusError} name="Nzyme Connect status" />
  }

  if (!configuration || !status) {
    return <LoadingSpinner />
  }

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-10">
            <h1>Nzyme Connect</h1>
          </div>

          <div className="col-md-2 text-end">
            <PageActions help="https://go.nzyme.org/connect" />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-3">
            <ConnectStatus status={status} refreshFailed={statusError !== null} />
          </div>
          <div className="col-md-9">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="About Nzyme Connect" />

                <p className="mb-0">
                  Nzyme Connect provides data and detection definitions to this cluster and monitors its health. A
                  free API key is available at{' '}
                  <a href="https://connect.nzyme.org/" target="_blank" rel="noreferrer">https://connect.nzyme.org/</a>.
                </p>
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Provided Data" helpLink="https://go.nzyme.org/connect-data" />

                <ProvidedData status={status} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Configuration"
                                       helpLink="https://go.nzyme.org/connect-configuration" />

                <table className="table table-sm table-hover table-striped mb-0">
                  <thead>
                  <tr>
                    <th>Configuration</th>
                    <th>Value</th>
                    <th>Actions</th>
                  </tr>
                  </thead>
                  <tbody>
                  <tr>
                    <td>Nzyme Connect enabled</td>
                    <td>
                      <ConfigurationValue value={configuration.connect_enabled.value}
                                          configKey={configuration.connect_enabled.key}
                                          required={true}
                                          boolean={true}/>
                    </td>
                    <td>
                      <ConfigurationModal config={configuration.connect_enabled}
                                          setGlobalConfig={setConfiguration}
                                          setLocalRevision={setLocalRevision}
                                          dbUpdateCallback={connectService.updateConfiguration}/>
                    </td>
                  </tr>
                  <tr>
                    <td>API Key</td>
                    <td>
                      <EncryptedConfigurationValue isSet={configuration.connect_api_key.value_is_set}
                                                   configKey={configuration.connect_api_key.key}
                                                   required={true}/>
                    </td>
                    <td>
                      <ConfigurationModal config={configuration.connect_api_key}
                                          setGlobalConfig={setConfiguration}
                                          setLocalRevision={setLocalRevision}
                                          dbUpdateCallback={connectService.updateConfiguration}/>
                    </td>
                  </tr>
                  </tbody>
                </table>
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}