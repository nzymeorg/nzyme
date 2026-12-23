import React from "react";
import {Link, useParams} from "react-router-dom";
import ApiRoutes from "../../../../util/ApiRoutes";
import VNCSessionDetails from "./VNCSessionDetails";
import usePageTitle from "../../../../util/UsePageTitle";
import PageActions from "../../../shared/PageActions";

export default function VNCSessionDetailsPage() {

  usePageTitle("VNC Session Details");

  const { sessionId } = useParams();

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.OVERVIEW}>Ethernet</Link></li>
                <li className="breadcrumb-item">Remote Access</li>
                <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.REMOTE.VNC.INDEX}>VNC Sessions</Link></li>
                <li className="breadcrumb-item active" aria-current="page">{sessionId}</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-9">
            <h1>
              VNC Session &quot;{sessionId}&quot;
            </h1>
          </div>
          <div className="col-3 text-end">
            <PageActions back={ApiRoutes.ETHERNET.REMOTE.VNC.INDEX} />
          </div>
        </div>

        <VNCSessionDetails sessionId={sessionId} />
      </React.Fragment>
  )

}
