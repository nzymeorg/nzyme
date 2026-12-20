import React, {useContext, useEffect, useState} from "react";
import {Link, Navigate, useLocation} from "react-router-dom";
import {UserContext} from "../../../../../App";
import {userHasPermission} from "../../../../../util/Tools";
import {toast} from "react-toastify";
import ApiRoutes from "../../../../../util/ApiRoutes";
import usePageTitle from "../../../../../util/UsePageTitle";
import useSelectedTenant from "../../../../system/tenantselector/useSelectedTenant";
import LoadingSpinner from "../../../../misc/LoadingSpinner";
import PageActions from "../../../../shared/PageActions";
import DeviceRecognitionService from "../../../../../services/ethernet/DeviceRecognitionService";
import DeviceRecognitionExclusionForm, {EFFECTS} from "./DeviceRecognitionExclusionForm";

const deviceRecognitionService = new DeviceRecognitionService();

const prefill = (mac, effect, definition) => {
  const values = {};

  if (mac) {
    values.name = "Exclude " + mac;
    values.mac = mac;
  }
  if (EFFECTS.includes(effect)) {
    values.effect = effect;
  }
  if (definition) {
    values.definitions = [definition];
  }

  return values;
}

export default function CreateDeviceRecognitionExclusionPage() {

  usePageTitle("Create Device Recognition Exclusion");

  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const canManage = userHasPermission(user, "ethernet_assets_manage");
  const query = new URLSearchParams(useLocation().search);
  const mac = query.get("mac");
  const definitionId = query.get("definition_id");
  const effect = query.get("effect");

  const [definition, setDefinition] = useState(null);
  const [redirect, setRedirect] = useState(false);

  useEffect(() => {
    setDefinition(null);
    if (!definitionId) {
      return;
    }

    let current = true;

    deviceRecognitionService.findDefinition(definitionId, organizationId, tenantId, (found) => {
      if (current) {
        setDefinition({id: definitionId, name: found.definition.name, vampire: found.definition.vampire});
      }
    }, () => {
      if (current) {
        setDefinition({id: definitionId, name: null});
      }
    });

    return () => { current = false; };
  }, [definitionId, organizationId, tenantId]);

  const create = (payload, onError) => {
    deviceRecognitionService.createExclusion(organizationId, tenantId, payload, () => {
      toast.success("Exclusion created.");
      setRedirect(true);
    }, onError);
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.INDEX} />
  }

  if (!canManage) {
    return (
      <div className="alert alert-warning">
        You do not have permission to create device recognition exclusions.{' '}
        <Link to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.INDEX}>Back to Exclusions</Link>
      </div>
    )
  }

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-12">
          <nav aria-label="breadcrumb">
            <ol className="breadcrumb">
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.OVERVIEW}>Ethernet</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.ASSETS.INDEX}>Assets</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.INDEX}>Device Recognition Exclusions</Link></li>
              <li className="breadcrumb-item active" aria-current="page">Create</li>
            </ol>
          </nav>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-8">
          <h1>Create Exclusion</h1>
        </div>

        <div className="col-4 text-end">
          <PageActions back={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.INDEX} />
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-xl-12 col-xxl-8">
          <div className="card">
            <div className="card-body">
              {definitionId && !definition ?
                <LoadingSpinner />
                : <DeviceRecognitionExclusionForm organizationId={organizationId}
                                                  tenantId={tenantId}
                                                  initialValues={prefill(mac, effect, definition)}
                                                  submitText="Create Exclusion"
                                                  onSubmit={create} />}
            </div>
          </div>
        </div>
      </div>
    </React.Fragment>
  )

}
