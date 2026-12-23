import React from "react";
import {Link, useParams} from "react-router-dom";
import ApiRoutes from "../../../../util/ApiRoutes";
import RemoteAccessSessionDetails from "./RemoteAccessSessionDetails";
import usePageTitle from "../../../../util/UsePageTitle";
import PageActions from "../../../shared/PageActions";

export default function RemoteAccessSessionDetailsPage({protocol}) {

  usePageTitle(protocol.title + " Session Details");

  const { sessionId } = useParams();

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.OVERVIEW}>Ethernet</Link></li>
                <li className="breadcrumb-item">Remote Access</li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.ETHERNET.REMOTE.PROTOCOL.INDEX(protocol.id)}>{protocol.title} Sessions</Link>
                </li>
                <li className="breadcrumb-item active" aria-current="page">{sessionId}</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-9">
            <h1>
              {protocol.title} Session &quot;{sessionId}&quot;
            </h1>
          </div>
          <div className="col-3 text-end">
            <PageActions back={ApiRoutes.ETHERNET.REMOTE.PROTOCOL.INDEX(protocol.id)} />
          </div>
        </div>

        <RemoteAccessSessionDetails protocol={protocol} sessionId={sessionId} />
      </React.Fragment>
  )

}
