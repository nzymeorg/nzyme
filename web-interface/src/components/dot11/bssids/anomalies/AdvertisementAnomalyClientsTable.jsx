import React, {useState} from "react";
import moment from "moment";
import numeral from "numeral";
import GenericWidgetLoadingSpinner from "../../../widgets/GenericWidgetLoadingSpinner";
import Paginator from "../../../misc/Paginator";
import AutomaticDot11MacAddressLink from "../../../shared/context/macs/AutomaticDot11MacAddressLink";
import SsidList from "./SsidList";

const SSIDS_PER_CLIENT = 16;
const SSIDS_COLLAPSED = 6;

const compared = (client) => {
  const answered = client.answered_ssids || [];
  const requested = client.requested_ssids || [];
  const shared = answered.filter((ssid) => requested.includes(ssid));

  return {
    shared: shared,
    answered: shared.concat(answered.filter((ssid) => !shared.includes(ssid))),
    requested: shared.concat(requested.filter((ssid) => !shared.includes(ssid)))
  }
}

// The number of SSIDs a client asked for is known. The SSIDs it was answered with are only recorded up to the limit.
function ComparedSsids({ssids, shared, expanded, onToggle, total = null}) {
  if (ssids.length === 0) {
    return <span className="text-muted">None</span>
  }

  const shown = expanded ? ssids : ssids.slice(0, SSIDS_COLLAPSED);

  return (
      <React.Fragment>
        {shown.map((ssid, i) => (
            <div key={i} className={"text-truncate" + (shared.includes(ssid) ? "" : " text-muted")} title={ssid}>
              <bdi>{ssid}</bdi>
            </div>
        ))}
        {expanded && total !== null && total > ssids.length ?
            <div className="text-muted" title={"At most " + SSIDS_PER_CLIENT + " are listed."}>
              +{numeral(total - ssids.length).format("0,0")} more
            </div> : null}
        {expanded && total === null && ssids.length >= SSIDS_PER_CLIENT ?
            <div className="text-muted">Only {SSIDS_PER_CLIENT} are recorded.</div> : null}
        {ssids.length > SSIDS_COLLAPSED ?
            <a href="#" onClick={onToggle} aria-expanded={expanded}>
              {expanded ? "Show fewer"
                  : "+" + numeral((total !== null ? Math.max(total, ssids.length) : ssids.length) - SSIDS_COLLAPSED)
                      .format("0,0") + " more"}
            </a> : null}
      </React.Fragment>
  )
}

const NONE_RECORDED = <span className="text-muted">None recorded</span>;

const dataFrames = (client) => {
  if (client.tx_frames === 0) {
    return NONE_RECORDED;
  }

  return numeral(client.tx_frames).format("0,0") + " sent, " + numeral(client.rx_frames).format("0,0") + " received";
}

const connectionAttempts = (client) => {
  if (client.connection_frames === 0 && client.tx_frames === 0) {
    return NONE_RECORDED;
  }

  return (
      <React.Fragment>
        {numeral(client.connection_frames).format("0,0")} connection frames,{" "}
        {numeral(client.tx_frames).format("0,0")} data frames sent
        {client.connected_ssids && client.connected_ssids.length > 0 ?
            <div><SsidList ssids={client.connected_ssids} limit={SSIDS_PER_CLIENT} /></div> : null}
      </React.Fragment>
  )
}

export default function AdvertisementAnomalyClientsTable({clients, page, setPage, perPage, swarm = false,
                                                         failed = false}) {

  const [expanded, setExpanded] = useState([]);

  const toggle = (mac) => (e) => {
    e.preventDefault();
    setExpanded((prev) => prev.includes(mac) ? prev.filter((m) => m !== mac) : [...prev, mac]);
  }

  if (failed) {
    return <div className="alert alert-warning mb-0">The clients could not be loaded.</div>
  }

  if (!clients) {
    return <GenericWidgetLoadingSpinner height={150} />
  }

  if (clients.total === 0) {
    return <div className="alert alert-info mb-0">No clients recorded.</div>
  }

  return (
      <React.Fragment>
        <table className="table table-sm table-hover table-striped mb-4 mt-3">
          <thead>
          <tr>
            <th>Client</th>
            {swarm ? <th>Recorded Connection Attempts</th> : null}
            <th>Probe Responses Received</th>
            <th>SSIDs in These Probe Responses</th>
            <th>SSIDs the Client Asked For</th>
            {swarm ? null : <th>Recorded Data Frames</th>}
            <th>First Seen</th>
            <th>Last Seen</th>
          </tr>
          </thead>
          <tbody>
          {clients.clients.map((client) => {
            const ssids = compared(client);
            const mac = client.client.mac.address;

            return (
                <tr key={client.client.mac.address}>
                  <td>
                    <AutomaticDot11MacAddressLink mac={client.client.mac.address}
                                                  type={client.client.type}
                                                  addressWithContext={client.client.mac} />
                  </td>
                  {swarm ?
                      <td className="text-break" style={{maxWidth: 320}}>{connectionAttempts(client)}</td> : null}
                  <td>{numeral(client.answered_frames).format("0,0")}</td>
                  <td style={{maxWidth: 260}}>
                    <ComparedSsids ssids={ssids.answered} shared={ssids.shared}
                                   expanded={expanded.includes(mac)} onToggle={toggle(mac)} />
                  </td>
                  <td style={{maxWidth: 260}}>
                    <ComparedSsids ssids={ssids.requested} shared={ssids.shared} total={client.requested_ssid_count}
                                   expanded={expanded.includes(mac)} onToggle={toggle(mac)} />
                  </td>
                  {swarm ? null : <td>{dataFrames(client)}</td>}
                  <td>{moment(client.first_seen).format()}</td>
                  <td>{moment(client.last_seen).format()}</td>
                </tr>
            )
          })}
          </tbody>
        </table>

        <Paginator itemCount={clients.total} perPage={perPage} setPage={setPage} page={page} />
      </React.Fragment>
  )

}
