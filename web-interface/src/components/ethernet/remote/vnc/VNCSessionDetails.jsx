import React, {useContext, useEffect, useState} from "react";
import {NOT_AVAILABLE} from "../shared/RemoteValues";
import {TapContext} from "../../../../App";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import LoadError from "../../../shared/LoadError";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import GenericConnectionStatus from "../../shared/GenericConnectionStatus";
import VNCService from "../../../../services/ethernet/VNCService";
import VNCAuthentication from "./VNCAuthentication";
import RemoteSessionEndpointsCard from "../shared/RemoteSessionEndpointsCard";
import RemoteSessionMetadataCard from "../shared/RemoteSessionMetadataCard";

const vncService = new VNCService();


export default function VNCSessionDetails({sessionId}) {

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [organizationId, tenantId] = useSelectedTenant();

  const [session, setSession] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [failure, setFailure] = useState(null);

  useEffect(() => {
    enableTapSelector(tapContext);

    return () => {
      disableTapSelector(tapContext);
    }
  }, [tapContext]);

  useEffect(() => {
    let current = true;
    setSession(null);
    setNotFound(false);
    setFailure(null);

    vncService.findSession(sessionId, organizationId, tenantId, selectedTaps,
        (found) => current && setSession(found), () => current && setNotFound(true),
        (error) => current && setFailure(error));

    return () => {
      current = false;
    }
  }, [sessionId, organizationId, tenantId, selectedTaps]);

  if (failure) {
    return <LoadError error={failure} name="details" className="mt-3" />
  }

  if (notFound) {
    return <div className="alert alert-info mb-0 mt-3">No VNC session recorded for this session ID by the selected taps.</div>
  }

  if (session == null) {
    return <LoadingSpinner />
  }

  return (
      <div className="row mt-3">
        <div className="col-md-4">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Details" />

              <dl className="mb-0 recorded-values">
                <dt>Connection Status</dt>
                <dd><GenericConnectionStatus status={session.connection_status} style="icon" /></dd>
                <dt>Client Protocol Version</dt>
                <dd>{session.client_version}</dd>
                <dt>Server Protocol Version</dt>
                <dd>{session.server_version}</dd>
                <dt>Offered Security Types</dt>
                <dd>{session.security_types_offered.length > 0 ? session.security_types_offered.join(", ") : NOT_AVAILABLE}</dd>
                <dt>Security Type</dt>
                <dd>{session.security_type ? session.security_type : NOT_AVAILABLE}</dd>
                <dt>Authentication</dt>
                <dd><VNCAuthentication authentication={session.authentication} /></dd>
                <dt>Failure Reason</dt>
                <dd>{session.failure_reason ? session.failure_reason : NOT_AVAILABLE}</dd>
                <dt>Reverse Connection</dt>
                <dd>{session.reverse_connection ? "Yes" : "No"}</dd>
                <dt>Desktop Name</dt>
                <dd>{session.desktop_name ? session.desktop_name : NOT_AVAILABLE}</dd>
                <dt>Desktop Size</dt>
                <dd>
                  {session.framebuffer_width !== null && session.framebuffer_height !== null
                      ? session.framebuffer_width + " x " + session.framebuffer_height : NOT_AVAILABLE}
                </dd>
              </dl>
            </div>
          </div>
        </div>

        <div className="col-md-4">
          <RemoteSessionEndpointsCard session={session} />
        </div>

        <div className="col-md-4">
          <RemoteSessionMetadataCard session={session} />
        </div>
      </div>
  )

}
