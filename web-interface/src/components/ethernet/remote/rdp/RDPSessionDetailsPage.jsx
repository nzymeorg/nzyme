import React from "react";
import {Link, useParams} from "react-router-dom";
import ApiRoutes from "../../../../util/ApiRoutes";
import RDPSessionDetails from "./RDPSessionDetails";
import usePageTitle from "../../../../util/UsePageTitle";
import PageActions from "../../../shared/PageActions";

export default function RDPSessionDetailsPage() {

  usePageTitle("RDP Session Details");

  const { sessionId } = useParams();

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.OVERVIEW}>Ethernet</Link></li>
                <li className="breadcrumb-item">Remote Access</li>
                <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.REMOTE.RDP.INDEX}>RDP Sessions</Link></li>
                <li className="breadcrumb-item active" aria-current="page">{sessionId}</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-9">
            <h1>
              RDP Session &quot;{sessionId}&quot;
            </h1>
          </div>
          <div className="col-3 text-end">
            <PageActions back={ApiRoutes.ETHERNET.REMOTE.RDP.INDEX} />
          </div>
        </div>

        <RDPSessionDetails sessionId={sessionId} />
      </React.Fragment>
  )

}
