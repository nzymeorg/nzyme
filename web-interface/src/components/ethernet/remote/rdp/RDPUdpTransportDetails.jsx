import React, {useContext, useEffect, useState} from "react";
import {NOT_AVAILABLE, textOrNotAvailable} from "../shared/RemoteValues";
import {Link} from "react-router-dom";
import numeral from "numeral";
import moment from "moment/moment";
import {TapContext} from "../../../../App";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import LoadError from "../../../shared/LoadError";
import FullCopyShortenedId from "../../../shared/FullCopyShortenedId";
import ApiRoutes from "../../../../util/ApiRoutes";
import {formatDurationMs} from "../../../../util/Tools";
import RDPService from "../../../../services/ethernet/RDPService";
import {udpHandshakeTitle, udpLinkMethodTitle} from "./RDPUdpTransportLabels";

const rdpService = new RDPService();


const text = textOrNotAvailable;

export default function RDPUdpTransportDetails({udpSessionKey}) {

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [organizationId, tenantId] = useSelectedTenant();

  const [transport, setTransport] = useState(null);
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
    setTransport(null);
    setNotFound(false);
    setFailure(null);

    rdpService.findUdpTransportOfConversation(udpSessionKey, organizationId, tenantId, selectedTaps,
        (found) => current && setTransport(found), () => current && setNotFound(true),
        (error) => current && setFailure(error));

    return () => {
      current = false;
    }
  }, [udpSessionKey, organizationId, tenantId, selectedTaps]);

  if (failure) {
    return <LoadError error={failure} name="details" className="mt-3" />
  }

  if (notFound) {
    return <div className="alert alert-info mb-0 mt-3">No RDP transport recorded for this session by the selected taps.</div>
  }

  if (transport == null) {
    return <LoadingSpinner />
  }

  return (
      <div className="row mt-3">
        <div className="col-md-4">
          <dl className="mb-0 recorded-values">
            <dt>RDP Session</dt>
            <dd>
              {transport.tcp_session_key
                  ? <Link to={ApiRoutes.ETHERNET.REMOTE.RDP.SESSION_DETAILS(transport.tcp_session_key)} className="machine-data">
                      <FullCopyShortenedId value={transport.tcp_session_key} />
                    </Link>
                  : <span className="text-muted">None recorded</span>}
            </dd>
            <dt>Matched By</dt>
            <dd>{transport.link_method ? udpLinkMethodTitle(transport.link_method) : NOT_AVAILABLE}</dd>
            <dt>Correlation ID</dt>
            <dd>{transport.correlation_id ? <span className="machine-data">{transport.correlation_id}</span> : NOT_AVAILABLE}</dd>
          </dl>
        </div>

        <div className="col-md-4">
          <dl className="mb-0 recorded-values">
            <dt>Mode</dt>
            <dd>{text(transport.mode)}</dd>
            <dt>Handshake</dt>
            <dd>{udpHandshakeTitle(transport.handshake)}</dd>
            <dt>Version</dt>
            <dd>{text(transport.version)}</dd>
            <dt>Requested Version</dt>
            <dd>{text(transport.requested_version)}</dd>
          </dl>
        </div>

        <div className="col-md-4">
          <dl className="mb-0 recorded-values">
            <dt>Upstream MTU</dt>
            <dd>{transport.upstream_mtu}</dd>
            <dt>Downstream MTU</dt>
            <dd>{transport.downstream_mtu}</dd>
            <dt>Bytes</dt>
            <dd>{numeral(transport.bytes_count).format("0,0b")}</dd>
            <dt>Duration</dt>
            <dd>{formatDurationMs(transport.duration_ms)}</dd>
            <dt>Established at</dt>
            <dd>{moment(transport.established_at).format()}</dd>
          </dl>
        </div>
      </div>
  )

}
