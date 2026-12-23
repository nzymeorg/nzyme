import React from "react";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import numeral from "numeral";
import {formatDurationMs} from "../../../../util/Tools";
import moment from "moment/moment";
import TCPSessionLink from "../../shared/TCPSessionLink";
import UDPSessionLink from "../../shared/UDPSessionLink";

export default function RemoteSessionMetadataCard({session, sessionKey = session.tcp_session_key, transport = "TCP"}) {

  return (
      <div className="card">
        <div className="card-body">
          <CardTitleWithControls title="Metadata" />

          <dl className="mb-0 recorded-values">
            <dt>Bytes</dt>
            <dd>{numeral(session.bytes_count).format("0,0b")}</dd>
            <dt>Duration</dt>
            <dd>{formatDurationMs(session.duration_ms)}</dd>
            <dt>Established at</dt>
            <dd>{moment(session.established_at).format()}</dd>
            <dt>Terminated at</dt>
            <dd>
              {session.terminated_at ? moment(session.terminated_at).format() : <span className="text-muted">n/a</span>}
            </dd>
            <dt>{transport === "UDP" ? "Underlying UDP Session" : "Underlying TCP Session"}</dt>
            <dd>
              {transport === "UDP"
                  ? <UDPSessionLink sessionId={sessionKey} startTime={session.established_at} />
                  : <TCPSessionLink sessionId={sessionKey} startTime={session.established_at} />}
            </dd>
          </dl>
        </div>
      </div>
  )

}
