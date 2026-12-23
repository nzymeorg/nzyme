import React from "react";
import {Link} from "react-router-dom";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import SSHSessionDetails from "../remote/ssh/SSHSessionDetails";
import VNCSessionDetails from "../remote/vnc/VNCSessionDetails";
import RDPSessionDetails from "../remote/rdp/RDPSessionDetails";
import RDPUdpTransportDetails from "../remote/rdp/RDPUdpTransportDetails";
import RemoteAccessSessionDetails from "../remote/protocols/RemoteAccessSessionDetails";
import {REMOTE_ACCESS_PROTOCOLS} from "../remote/protocols/RemoteAccessProtocols";
import ApiRoutes from "../../../util/ApiRoutes";
import {filteredLink} from "../assets/details/AssetProfileHelpers";
import SOCKSTunnelDetails from "../tunnels/socks/SOCKSTunnelDetails";
import VPNTunnelDetails from "../tunnels/vpn/VPNTunnelDetails";
import Ipv6TransitionTunnelDetails from "../tunnels/ipv6transition/Ipv6TransitionTunnelDetails";
import NTPTransactionDetails from "../time/ntp/NTPTransactionDetails";
import STUNSessionDetails from "../nat/traversal/shared/STUNSessionDetails";
import RTSPStreamDetails from "../streams/rtsp/RTSPStreamDetails";
import TLSSessionDetails from "../tls/TLSSessionDetails";

export default function L4TagDetails({session, type}) {

  if (session.tags === null || session.tags.length === 0) {
    return null;
  }

  const ssh = () => {
    if (session.tags.includes("SSH")) {
      return (
          <div className="row mt-3">
            <div className="col-12">
              <div className="card">
                <div className="card-body card-container">
                  <CardTitleWithControls title="Encapsulated SSH Session"
                                         internalLink={ApiRoutes.ETHERNET.REMOTE.SSH.SESSION_DETAILS(session.session_key)} />

                  <SSHSessionDetails sessionId={session.session_key} />
                </div>
              </div>
            </div>
          </div>
      )
    }
  }

  const vnc = () => {
    if (session.tags.includes("VNC")) {
      return (
          <div className="row mt-3">
            <div className="col-12">
              <div className="card">
                <div className="card-body card-container">
                  <CardTitleWithControls title="Encapsulated VNC Session"
                                         internalLink={ApiRoutes.ETHERNET.REMOTE.VNC.SESSION_DETAILS(session.session_key)} />

                  <VNCSessionDetails sessionId={session.session_key} />
                </div>
              </div>
            </div>
          </div>
      )
    }
  }

  const rdp = () => {
    if (session.tags.includes("RDP") && type === "UDP") {
      return (
          <div className="row mt-3">
            <div className="col-12">
              <div className="card">
                <div className="card-body card-container">
                  <CardTitleWithControls title="Encapsulated RDP UDP Transport" />

                  <RDPUdpTransportDetails udpSessionKey={session.session_key} />
                </div>
              </div>
            </div>
          </div>
      )
    }

    if (session.tags.includes("RDP")) {
      return (
          <div className="row mt-3">
            <div className="col-12">
              <div className="card">
                <div className="card-body card-container">
                  <CardTitleWithControls title="Encapsulated RDP Session"
                                         internalLink={ApiRoutes.ETHERNET.REMOTE.RDP.SESSION_DETAILS(session.session_key)} />

                  <RDPSessionDetails sessionId={session.session_key} />
                </div>
              </div>
            </div>
          </div>
      )
    }
  }

  const remoteAccess = () => {
    return REMOTE_ACCESS_PROTOCOLS
        .filter((protocol) => protocol.transport === type && session.tags.includes(protocol.tag))
        .map((protocol) => (
            <div className="row mt-3" key={protocol.id}>
              <div className="col-12">
                <div className="card">
                  <div className="card-body card-container">
                    <CardTitleWithControls title={"Encapsulated " + protocol.title + " Session"}
                                           internalLink={ApiRoutes.ETHERNET.REMOTE.PROTOCOL.SESSION_DETAILS(protocol.id, session.session_key)} />

                    <RemoteAccessSessionDetails protocol={protocol} sessionId={session.session_key} />
                  </div>
                </div>
              </div>
            </div>
        ));
  }

  const snmp = () => {
    if (!session.tags.includes("SNMP") || type !== "UDP") {
      return null;
    }

    // Agents listen on port 161. A notification goes from an agent to port 162 of a manager.
    const sourceIsAgent = session.source.port === 161
        || (session.destination.port === 162 && session.destination.port !== session.source.port);
    const agent = sourceIsAgent ? session.source : session.destination;
    const manager = sourceIsAgent ? session.destination : session.source;

    const filters = {
      manager_address: [{ field: "manager_address", operator: "equals", value: manager.address }],
      agent_address: [{ field: "agent_address", operator: "equals", value: agent.address }]
    };

    return (
        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body card-container">
                <CardTitleWithControls title="Encapsulated SNMP Messages" />

                <p className="mb-0">
                  SNMP messages are counted per manager and agent.{' '}
                  <Link to={filteredLink(ApiRoutes.ETHERNET.REMOTE.SNMP.INDEX, filters)}>
                    Show the SNMP messages between {manager.address} and {agent.address}
                  </Link>
                </p>
              </div>
            </div>
          </div>
        </div>
    )
  }

  const socks = () => {
    if (session.tags.includes("SOCKS")) {
      return (
          <div className="row mt-3">
            <div className="col-12">
              <div className="card">
                <div className="card-body card-container">
                  <CardTitleWithControls title="Encapsulated SOCKS Tunnel"
                                         internalLink={ApiRoutes.ETHERNET.TUNNELS.SOCKS.TUNNEL_DETAILS(session.session_key)} />

                  <SOCKSTunnelDetails sessionId={session.session_key} />
                </div>
              </div>
            </div>
          </div>
      )
    }
  }

  const ipv6Transition = () => {
    if (session.tags.includes("Teredo")) {
      return (
          <div className="row mt-3">
            <div className="col-12">
              <div className="card">
                <div className="card-body card-container">
                  <CardTitleWithControls title="Encapsulated IPv6 Transition Tunnel" />

                  <Ipv6TransitionTunnelDetails l4Type={type}
                                               l4SessionKey={session.session_key}
                                               l4StartTime={session.start_time} />
                </div>
              </div>
            </div>
          </div>
      )
    }
  }

  const vpn = () => {
    if (session.tags.includes("WireGuard") || session.tags.includes("OpenVPN") || session.tags.includes("DERP")) {
      return (
          <div className="row mt-3">
            <div className="col-12">
              <div className="card">
                <div className="card-body card-container">
                  <CardTitleWithControls title="Encapsulated VPN Connection" />

                  <VPNTunnelDetails l4Type={type}
                                    l4SessionKey={session.session_key}
                                    l4StartTime={session.start_time} />
                </div>
              </div>
            </div>
          </div>
      )
    }
  }

  const ntp = () => {
    if (session.tags.includes("NTP")) {
      return (
        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body card-container">
                <CardTitleWithControls title="Encapsulated NTP Transaction" />

                <NTPTransactionDetails transactionId={session.session_key} />
              </div>
            </div>
          </div>
        </div>
      )
    }
  }

  const tls = () => {
    if (session.tags.includes("TLS")) {
      return (
        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body card-container">
                <CardTitleWithControls title="Encapsulated TLS Session"
                                       internalLink={ApiRoutes.ETHERNET.TLS.SESSIONS.DETAILS(session.session_key)} />

                <TLSSessionDetails sessionKey={session.session_key} />
              </div>
            </div>
          </div>
        </div>
      )
    }
  }

  const rtsp = () => {
    if (session.tags.includes("RTSP")) {
      return (
        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body card-container">
                <CardTitleWithControls title="Encapsulated RTSP Setup and/or Stream" />

                <RTSPStreamDetails sessionKey={session.session_key} />
              </div>
            </div>
          </div>
        </div>
      )
    }
  }

  return (
      <React.Fragment>
        {ssh()}
        {vnc()}
        {rdp()}
        {remoteAccess()}
        {snmp()}
        {socks()}
        {vpn()}
        {ipv6Transition()}
        {tls()}
        {ntp()}
        {rtsp()}
      </React.Fragment>
  )

}