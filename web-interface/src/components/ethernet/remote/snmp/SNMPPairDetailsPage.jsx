import React from "react";
import {Link, useParams} from "react-router-dom";
import ApiRoutes from "../../../../util/ApiRoutes";
import SNMPPairDetails from "./SNMPPairDetails";
import usePageTitle from "../../../../util/UsePageTitle";
import PageActions from "../../../shared/PageActions";

export default function SNMPPairDetailsPage() {

  usePageTitle("SNMP Manager and Agent Details");

  const { pairKey } = useParams();

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.OVERVIEW}>Ethernet</Link></li>
                <li className="breadcrumb-item">Remote Access</li>
                <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.REMOTE.SNMP.INDEX}>SNMP</Link></li>
                <li className="breadcrumb-item active" aria-current="page">{pairKey}</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-9">
            <h1>
              SNMP Manager and Agent &quot;{pairKey}&quot;
            </h1>
          </div>
          <div className="col-3 text-end">
            <PageActions back={ApiRoutes.ETHERNET.REMOTE.SNMP.INDEX} />
          </div>
        </div>

        <SNMPPairDetails pairKey={pairKey} />
      </React.Fragment>
  )

}
