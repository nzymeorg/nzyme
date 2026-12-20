import React, {useState} from "react";
import {Link, Navigate, useLocation} from "react-router-dom";
import {toast} from "react-toastify";
import ApiRoutes from "../../../../util/ApiRoutes";
import usePageTitle from "../../../../util/UsePageTitle";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import IcmpService from "../../../../services/ethernet/IcmpService";
import IcmpExclusionForm, {DETECTION_TYPES} from "./IcmpExclusionForm";
import PageActions from "../../../shared/PageActions";

const icmpService = new IcmpService();

const prefill = (query) => {
  const type = query.get("type");
  const source = query.get("source");
  const sourceMac = query.get("source_mac");
  const gateway = query.get("gateway");

  if (!source && !sourceMac && !gateway) {
    return undefined;
  }

  return {
    name: "Exclude " + (source ? source : sourceMac ? sourceMac : gateway),
    description: "Created from an alert.",
    detection_types: DETECTION_TYPES.some((t) => t.value === type) ? [type] : [],
    source_cidr: source ? source : "",
    source_mac: sourceMac ? sourceMac : "",
    gateway_cidr: gateway ? gateway : ""
  };
}

export default function CreateIcmpExclusionPage() {

  usePageTitle("Create ICMP Exclusion");

  const [organizationId, tenantId] = useSelectedTenant();
  const [redirect, setRedirect] = useState(false);
  const query = new URLSearchParams(useLocation().search);

  const create = (payload, onError) => {
    icmpService.createExclusion(organizationId, tenantId, payload, () => {
      toast.success("Exclusion created.");
      setRedirect(true);
    }, onError);
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.ETHERNET.ICMP.EXCLUSIONS.INDEX} />
  }

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-12">
          <nav aria-label="breadcrumb">
            <ol className="breadcrumb">
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.OVERVIEW}>Ethernet</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.ICMP.OVERVIEW}>ICMP</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.ICMP.EXCLUSIONS.INDEX}>Exclusions</Link></li>
              <li className="breadcrumb-item active" aria-current="page">Create</li>
            </ol>
          </nav>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-8"><h1>Create Exclusion</h1></div>
        <div className="col-4 text-end">
          <PageActions back={ApiRoutes.ETHERNET.ICMP.EXCLUSIONS.INDEX} />
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-xl-12 col-xxl-8">
          <div className="card">
            <div className="card-body">
              <IcmpExclusionForm initialValues={prefill(query)} submitText="Create Exclusion" onSubmit={create} />
            </div>
          </div>
        </div>
      </div>
    </React.Fragment>
  )

}
