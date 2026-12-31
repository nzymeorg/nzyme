import React, {useEffect, useState} from "react";
import {Link, Navigate, useLocation} from "react-router-dom";
import {toast} from "react-toastify";
import ApiRoutes from "../../../../../util/ApiRoutes";
import usePageTitle from "../../../../../util/UsePageTitle";
import useSelectedTenant from "../../../../system/tenantselector/useSelectedTenant";
import LoadingSpinner from "../../../../misc/LoadingSpinner";
import PageActions from "../../../../shared/PageActions";
import Dot11Service from "../../../../../services/Dot11Service";
import {DEVICE_DEFINITIONS_HELP_LINKS} from "../DeviceDefinitionLinks";
import DeviceExclusionForm from "./DeviceExclusionForm";

const dot11Service = new Dot11Service();

const MAX_NAME_LENGTH = 255;

const prefill = (definition, bssid) => {
  const values = {};

  if (definition) {
    values.definition = {id: definition.id, name: definition.name};
  }

  if (bssid) {
    values.bssid = bssid;
  }

  if (definition && bssid) {
    values.name = definition.name + " at " + bssid;
  } else if (definition) {
    values.name = definition.name;
  } else if (bssid) {
    values.name = "BSSID " + bssid;
  }

  if (values.name) {
    values.name = values.name.substring(0, MAX_NAME_LENGTH);
  }

  return values;
}

export default function CreateDeviceExclusionPage() {

  usePageTitle("Create Device Definition Exclusion");

  const [organizationId, tenantId] = useSelectedTenant();
  const query = new URLSearchParams(useLocation().search);
  const definitionId = query.get("definition_id");
  const bssid = query.get("bssid");

  const [definition, setDefinition] = useState(undefined);
  const [created, setCreated] = useState(null);

  useEffect(() => {
    if (!definitionId) {
      setDefinition(null);
      return undefined;
    }

    const request = new AbortController();

    setDefinition(undefined);
    dot11Service.findDeviceDefinition(definitionId, setDefinition, () => setDefinition(null), request.signal);

    return () => request.abort();
  }, [definitionId]);

  const create = (payload, onError) => {
    dot11Service.createDeviceExclusion(organizationId, tenantId, payload, (response) => {
      toast.success("Exclusion created.");
      setCreated(response.data);
    }, onError);
  }

  if (created) {
    return <Navigate to={created.uuid ? ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.EXCLUSIONS.DETAILS(created.uuid)
        : ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS} />
  }

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.OVERVIEW}>WiFi</Link></li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.INDEX}>BSSIDs</Link>
                </li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS}>Settings</Link>
                </li>
                <li className="breadcrumb-item active" aria-current="page">Create Device Definition Exclusion</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-8">
            <h1>Create Device Definition Exclusion</h1>
          </div>

          <div className="col-4 text-end">
            <PageActions back={ApiRoutes.DOT11.NETWORKS.BSSIDS.SETTINGS}
                         help={DEVICE_DEFINITIONS_HELP_LINKS.EXCLUSIONS} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-8">
            <div className="card">
              <div className="card-body">
                {definition === undefined ? <LoadingSpinner />
                    : <DeviceExclusionForm organizationId={organizationId}
                                           tenantId={tenantId}
                                           initialValues={prefill(definition, bssid)}
                                           submitText="Create Exclusion"
                                           onSubmit={create} />}
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
