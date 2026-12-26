import React, {useContext, useEffect, useState} from "react";
import {TapContext} from "../../../../App";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import LoadError from "../../../shared/LoadError";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import GenericConnectionStatus from "../../shared/GenericConnectionStatus";
import RemoteSessionEndpointsCard from "../shared/RemoteSessionEndpointsCard";
import RemoteSessionMetadataCard from "../shared/RemoteSessionMetadataCard";
import RemoteAccessFieldValue from "./RemoteAccessFieldValue";

export default function RemoteAccessSessionDetails({protocol, sessionId}) {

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

    protocol.service.findSession(sessionId, organizationId, tenantId, selectedTaps,
        (found) => current && setSession(found), () => current && setNotFound(true),
        (error) => current && setFailure(error));

    return () => {
      current = false;
    }
  }, [protocol, sessionId, organizationId, tenantId, selectedTaps]);

  if (failure) {
    return <LoadError error={failure} name="details" className="mt-3" />
  }

  if (notFound) {
    return (
        <div className="alert alert-info mb-0 mt-3">
          No {protocol.title} session recorded for this session ID by the selected taps.
        </div>
    )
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
                {protocol.fields.map((field) => (
                    <React.Fragment key={field.name}>
                      <dt>{field.title}</dt>
                      <dd><RemoteAccessFieldValue field={field} value={session.attributes[field.name]} /></dd>
                    </React.Fragment>
                ))}
              </dl>
            </div>
          </div>
        </div>

        <div className="col-md-4">
          <RemoteSessionEndpointsCard session={session} />
        </div>

        <div className="col-md-4">
          <RemoteSessionMetadataCard session={session} sessionKey={session.session_key} transport={protocol.transport} />
        </div>
      </div>
  )

}
