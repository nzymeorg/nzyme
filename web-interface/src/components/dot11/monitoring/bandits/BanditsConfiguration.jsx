import React, {useEffect, useState} from "react";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import Dot11Service from "../../../../services/Dot11Service";
import ConfigurationValue from "../../../configuration/ConfigurationValue";
import ConfigurationModal from "../../../configuration/modal/ConfigurationModal";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";

const dot11Service = new Dot11Service();

export default function BanditsConfiguration() {

  const [organizationId, tenantId] = useSelectedTenant();

  const [configuration, setConfiguration] = useState(null);
  const [localRevision, setLocalRevision] = useState(0);

  useEffect(() => {
    let current = true;

    setConfiguration(null);
    dot11Service.getBanditsConfiguration(organizationId, tenantId, (response) => {
      if (current) {
        setConfiguration(response);
      }
    });

    return () => { current = false; }
  }, [localRevision, organizationId, tenantId]);

  if (!configuration) {
    return <LoadingSpinner />
  }

  return (
    <table className="table table-sm table-hover table-striped">
      <thead>
      <tr>
        <th>Configuration</th>
        <th>Value</th>
        <th>Actions</th>
      </tr>
      </thead>
      <tbody>
      <tr>
        <td>{configuration.alert_on_built_in.key_human_readable}</td>
        <td>
          <ConfigurationValue value={configuration.alert_on_built_in.value}
                              configKey={configuration.alert_on_built_in.key}
                              required={true}
                              boolean={true} />
        </td>
        <td>
          <ConfigurationModal config={configuration.alert_on_built_in}
                              setGlobalConfig={setConfiguration}
                              setLocalRevision={setLocalRevision}
                              organizationId={organizationId}
                              tenantId={tenantId}
                              dbUpdateCallback={dot11Service.updateBanditsConfiguration} />
        </td>
      </tr>
      </tbody>
    </table>
  )

}
