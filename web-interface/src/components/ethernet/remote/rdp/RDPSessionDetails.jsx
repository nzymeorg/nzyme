import React, {useContext, useEffect, useState} from "react";
import {NOT_AVAILABLE, textOrNotAvailable} from "../shared/RemoteValues";
import {TapContext} from "../../../../App";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import LoadError from "../../../shared/LoadError";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import GenericConnectionStatus from "../../shared/GenericConnectionStatus";
import RDPService from "../../../../services/ethernet/RDPService";
import RemoteSessionEndpointsCard from "../shared/RemoteSessionEndpointsCard";
import RemoteSessionMetadataCard from "../shared/RemoteSessionMetadataCard";
import RDPUdpTransportsCard from "./RDPUdpTransportsCard";
import numeral from "numeral";

const rdpService = new RDPService();

const text = textOrNotAvailable;
const list = (values) => values.length > 0 ? values.join(", ") : NOT_AVAILABLE;

export default function RDPSessionDetails({sessionId}) {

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

    rdpService.findSession(sessionId, organizationId, tenantId, selectedTaps,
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
    return <div className="alert alert-info mb-0 mt-3">No RDP session recorded for this session ID by the selected taps.</div>
  }

  if (session == null) {
    return <LoadingSpinner />
  }

  return (
      <React.Fragment>
        <div className="row mt-3">
          <div className="col-md-4">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Details" />

                <dl className="mb-0 recorded-values">
                  <dt>Connection Status</dt>
                  <dd><GenericConnectionStatus status={session.connection_status} style="icon" /></dd>
                  <dt>Negotiation</dt>
                  <dd>{session.negotiation}</dd>
                  <dt>Requested Security Protocols</dt>
                  <dd>{list(session.requested_protocols)}</dd>
                  <dt>Security Protocol</dt>
                  <dd>{text(session.security_protocol)}</dd>
                  <dt>Negotiation Failure</dt>
                  <dd>{text(session.negotiation_failure)}</dd>
                  <dt>Client Flags</dt>
                  <dd>{list(session.client_flags)}</dd>
                  <dt>UDP Transport</dt>
                  <dd>{session.udp_transport ? session.udp_transport : <span className="text-muted">None</span>}</dd>
                  <dt>UDP Bytes</dt>
                  <dd>{session.udp_transport ? numeral(session.udp_bytes_count).format("0,0b") : NOT_AVAILABLE}</dd>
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

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Client" />

                <div className="row">
                  <div className="col-md-4">
                    <dl className="mb-0 recorded-values">
                      <dt>Cookie</dt>
                      <dd>{text(session.cookie)}</dd>
                      <dt>Routing Token</dt>
                      <dd>{text(session.routing_token)}</dd>
                      <dt>Correlation ID</dt>
                      <dd>
                        {session.correlation_id
                            ? <span className="machine-data">{session.correlation_id}</span> : NOT_AVAILABLE}
                      </dd>
                    </dl>
                  </div>
                  <div className="col-md-4">
                    <dl className="mb-0 recorded-values">
                      <dt>Client Name</dt>
                      <dd>{text(session.client_name)}</dd>
                      <dt>Client Build</dt>
                      <dd>{text(session.client_build)}</dd>
                    </dl>
                  </div>
                  <div className="col-md-4">
                    <dl className="mb-0 recorded-values">
                      <dt>Keyboard Layout</dt>
                      <dd>
                        {session.keyboard_layout !== null
                            ? "0x" + session.keyboard_layout.toString(16).toUpperCase().padStart(8, "0") : NOT_AVAILABLE}
                      </dd>
                      <dt>Desktop Size</dt>
                      <dd>
                        {session.desktop_width !== null && session.desktop_height !== null
                            ? session.desktop_width + " x " + session.desktop_height : NOT_AVAILABLE}
                      </dd>
                    </dl>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <RDPUdpTransportsCard sessionId={sessionId} />
          </div>
        </div>
      </React.Fragment>
  )

}
