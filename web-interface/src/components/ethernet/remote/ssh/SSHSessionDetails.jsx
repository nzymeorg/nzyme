import React, {useContext, useEffect, useState} from "react";
import {TapContext} from "../../../../App";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import GenericConnectionStatus from "../../shared/GenericConnectionStatus";
import SSHVersion from "./SSHVersion";
import L4Address from "../../shared/L4Address";
import InternalAddressOnlyWrapper from "../../shared/InternalAddressOnlyWrapper";
import EthernetMacAddress from "../../../shared/context/macs/EthernetMacAddress";
import numeral from "numeral";
import {formatDurationMs} from "../../../../util/Tools";
import moment from "moment/moment";
import TCPSessionLink from "../../shared/TCPSessionLink";
import SSHService from "../../../../services/ethernet/SSHService";
import {SSHDirectionalAlgorithm} from "./SSHAlgorithmValues";
import SSHOfferedAlgorithms from "./SSHOfferedAlgorithms";
import {NOT_AVAILABLE} from "../shared/RemoteValues";
import PivotLink from "../../../shared/PivotLink";
import {filteredLink} from "../../assets/details/AssetProfileHelpers";
import ApiRoutes from "../../../../util/ApiRoutes";
import {dhGroupTitle} from "../../shared/DiffieHellmanGroups";

const sshService = new SSHService();

export default function SSHSessionDetails({ sessionId }) {

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [organizationId, tenantId] = useSelectedTenant();

  const [session, setSession] = useState(null);

  useEffect(() => {
    enableTapSelector(tapContext);

    return () => {
      disableTapSelector(tapContext);
    }
  }, [tapContext]);

  useEffect(() => {
    setSession(null);
    sshService.findSession(sessionId, organizationId, tenantId, selectedTaps, setSession);
  }, [sessionId, organizationId, tenantId, selectedTaps])

  if (session == null) {
    return <LoadingSpinner />
  }

  const negotiated = session.negotiated_algorithms;
  const hostKey = session.host_key;

  // Without the offered algorithms nothing was recorded, so a missing name does not mean that none was in common.
  const missing = session.client_algorithms && session.server_algorithms
      ? <span className="text-muted">None in common</span> : NOT_AVAILABLE;

  // A cipher that authenticates on its own takes the place of the MAC.
  const mac = (algorithm, cipher) => algorithm ? algorithm : (cipher && /gcm|poly1305/i.test(cipher) ? "Implicit" : null);

  return (
      <React.Fragment>
        <div className="row mt-3">
          <div className="col-md-4">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Details" />

                <dl className="mb-0 recorded-values">
                  <dt>Connection Status</dt>
                  <dd><GenericConnectionStatus status={session.connection_status}/></dd>
                  <dt>Client SSH Version</dt>
                  <dd><SSHVersion version={session.client_version} /></dd>
                  <dt>Server SSH Version</dt>
                  <dd><SSHVersion version={session.server_version} /></dd>
                </dl>
              </div>
            </div>
          </div>

          <div className="col-md-4">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Session Source &amp; Destination" />

                <dl className="mb-0 recorded-values">
                  <dt>Client Address</dt>
                  <dd><L4Address full={true} address={session.client} hidePort={true}/></dd>
                  <dt>Client Asset</dt>
                  <dd>
                    <InternalAddressOnlyWrapper
                        address={session.client}
                        inner={session.client ?
                            <EthernetMacAddress addressWithContext={session.client.mac} withAssetLink withAssetName />
                            : null } />
                  </dd>
                  <dt>Server Address</dt>
                  <dd><L4Address full={true} address={session.server} hidePort={true}/></dd>
                  <dt>Server Asset</dt>
                  <dd>
                    <InternalAddressOnlyWrapper
                        address={session.server}
                        inner={session.server ?
                            <EthernetMacAddress addressWithContext={session.server.mac} withAssetLink withAssetName />
                            : null} />
                  </dd>
                </dl>
              </div>
            </div>
          </div>

          <div className="col-md-4">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Metadata" />

                <dl className="mb-0 recorded-values">
                  <dt>Tunneled Bytes</dt>
                  <dd>{numeral(session.tunneled_bytes).format("0,0b")}</dd>
                  <dt>Duration</dt>
                  <dd>{formatDurationMs(session.duration_ms)}</dd>
                  <dt>Established at</dt>
                  <dd>{moment(session.established_at).format()}</dd>
                  <dt>Terminated at</dt>
                  <dd>
                    {session.terminated_at ? moment(session.terminated_at).format() :
                        <span className="text-muted">n/a</span>}
                  </dd>
                  <dt>Underlying TCP Session</dt>
                  <dd><TCPSessionLink sessionId={session.tcp_session_key} startTime={session.established_at} /></dd>
                </dl>
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Negotiated Algorithms"
                                       helpLink="https://go.nzyme.org/ethernet-ssh-algorithms" />

                <dl className="mb-0 recorded-values">
                  <dt>Key Exchange</dt>
                  <dd>{negotiated.kex ? negotiated.kex : missing}</dd>
                  {session.kex_dh_group ?
                      <React.Fragment>
                        <dt>Key Exchange Group</dt>
                        <dd>{dhGroupTitle(session.kex_dh_group)}</dd>
                      </React.Fragment> : null}
                  {session.kex_group_bits ?
                      <React.Fragment>
                        <dt>Key Exchange Group Size</dt>
                        <dd>{numeral(session.kex_group_bits).format("0,0")} bits</dd>
                      </React.Fragment> : null}
                  <dt>Host Key Algorithm</dt>
                  <dd>{negotiated.host_key ? negotiated.host_key : missing}</dd>
                  <dt>Cipher</dt>
                  <dd>
                    <SSHDirectionalAlgorithm clientToServer={negotiated.encryption_client_to_server}
                                             serverToClient={negotiated.encryption_server_to_client}
                                             missing={missing} />
                  </dd>
                  <dt>MAC</dt>
                  <dd>
                    <SSHDirectionalAlgorithm
                        clientToServer={mac(negotiated.mac_client_to_server, negotiated.encryption_client_to_server)}
                        serverToClient={mac(negotiated.mac_server_to_client, negotiated.encryption_server_to_client)}
                        missing={missing} />
                  </dd>
                  <dt>Compression</dt>
                  <dd>
                    <SSHDirectionalAlgorithm clientToServer={negotiated.compression_client_to_server}
                                             serverToClient={negotiated.compression_server_to_client}
                                             missing={missing} />
                  </dd>
                </dl>
              </div>
            </div>
          </div>

          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Host Key"
                                       helpLink="https://go.nzyme.org/ethernet-ssh-host-key" />

                {hostKey ?
                    <dl className="mb-0 recorded-values">
                      <dt>Type</dt>
                      <dd>{hostKey.key_type}</dd>
                      <dt>Size</dt>
                      <dd>{hostKey.bits ? numeral(hostKey.bits).format("0,0") + " bits" : NOT_AVAILABLE}</dd>
                      <dt>Fingerprint</dt>
                      <dd>
                        <span className="machine-data">{hostKey.fingerprint}</span>{" "}
                        <PivotLink to={filteredLink(ApiRoutes.ETHERNET.REMOTE.SSH.INDEX, {
                                     host_key_fingerprint: [
                                       {field: "host_key_fingerprint", operator: "equals", value: hostKey.fingerprint}
                                     ]
                                   })}
                                   title="Sessions with this host key"
                                   icon={true} />
                      </dd>
                      <dt>Host Certificate</dt>
                      <dd>{hostKey.certificate ? "Yes" : "No"}</dd>
                    </dl>
                    : <div className="mb-0 alert alert-info">No host key was observed for this session.</div>}
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Offered Algorithms"
                                       helpLink="https://go.nzyme.org/ethernet-ssh-offered-algorithms" />

                <SSHOfferedAlgorithms client={session.client_algorithms}
                                      server={session.server_algorithms}
                                      negotiated={negotiated} />
              </div>
            </div>
          </div>
        </div>

      </React.Fragment>
  )

}