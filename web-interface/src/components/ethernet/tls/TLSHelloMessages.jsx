import React from "react";
import OfferedValues from "../shared/OfferedValues";
import {NOT_AVAILABLE} from "../remote/shared/RemoteValues";
import {cipherSuiteName} from "./TLSCipherSuite";
import {ecPointFormatName, extensionName, groupName, signatureAlgorithmName} from "./TLSRegistry";

export default function TLSHelloMessages({session, clientHello, serverHello}) {

  const noClientHello = <div className="mb-0 alert alert-info">No ClientHello was observed. The tap likely started recording after the handshake began.</div>;
  const noServerHello = <div className="mb-0 alert alert-info">No ServerHello was observed. The server did not respond, or the tap did not see its side of the handshake.</div>;

  if (!clientHello && !serverHello) {
    return (
        <React.Fragment>
          <div className="mb-2">{noClientHello}</div>
          {noServerHello}
        </React.Fragment>
    )
  }

  const client = (value) => clientHello ? value(clientHello) : NOT_AVAILABLE;
  const server = (value) => serverHello ? value(serverHello) : NOT_AVAILABLE;

  const versions = (hello) => `${hello.record_version ? hello.record_version : "n/a"} / ${hello.legacy_version ? hello.legacy_version : "n/a"}`;

  const yesNo = (value) => {
    if (value === null || value === undefined) {
      return NOT_AVAILABLE;
    }

    return value ? "Yes" : "No";
  }

  return (
      <React.Fragment>
        {clientHello ? null : <div className="mb-3">{noClientHello}</div>}
        {serverHello ? null : <div className="mb-3">{noServerHello}</div>}

        <table className="table table-sm table-hover table-striped mb-0">
          <thead>
          <tr>
            <th>Field</th>
            <th style={{width: "43%"}}>Client Hello</th>
            <th style={{width: "43%"}}>Server Hello</th>
          </tr>
          </thead>
          <tbody>
          <tr>
            <td className="text-nowrap">Record / Legacy Version</td>
            <td>{client(versions)}</td>
            <td>{server(versions)}</td>
          </tr>
          <tr>
            <td className="text-nowrap">Versions</td>
            <td>
              {client(hello => hello.supported_versions.length > 0 ?
                  <OfferedValues values={hello.supported_versions} chosen={session.version} />
                  : <span className="text-muted">Not sent (legacy version applies)</span>)}
            </td>
            <td>{server(() => session.version ? session.version : NOT_AVAILABLE)}</td>
          </tr>
          <tr>
            <td className="text-nowrap">Cipher Suites</td>
            <td>{client(hello => <OfferedValues values={hello.cipher_suites} chosen={session.cipher_suite} nameOf={cipherSuiteName} />)}</td>
            <td>{server(() => cipherSuiteName(session.cipher_suite))}</td>
          </tr>
          <tr>
            <td className="text-nowrap">Extensions</td>
            <td>{client(hello => <OfferedValues values={hello.extensions} nameOf={extensionName} />)}</td>
            <td>{server(hello => <OfferedValues values={hello.extensions} nameOf={extensionName} />)}</td>
          </tr>
          <tr>
            <td className="text-nowrap">Supported Groups</td>
            <td>{client(hello => <OfferedValues values={hello.supported_groups} chosen={session.key_exchange_group} nameOf={groupName} />)}</td>
            <td></td>
          </tr>
          <tr>
            <td className="text-nowrap">Signature Algorithms</td>
            <td>{client(hello => <OfferedValues values={hello.signature_algorithms} chosen={session.key_exchange_signature_algorithm} nameOf={signatureAlgorithmName} />)}</td>
            <td></td>
          </tr>
          <tr>
            <td className="text-nowrap">EC Point Formats</td>
            <td>{client(hello => <OfferedValues values={hello.ec_point_formats} nameOf={ecPointFormatName} />)}</td>
            <td></td>
          </tr>
          <tr>
            <td className="text-nowrap">Session ID Present</td>
            <td>{client(hello => yesNo(hello.session_id_present))}</td>
            <td></td>
          </tr>
          <tr>
            <td className="text-nowrap">Offers Session Ticket</td>
            <td>{client(hello => yesNo(hello.offers_session_ticket))}</td>
            <td></td>
          </tr>
          <tr>
            <td className="text-nowrap">Offers Pre-Shared Key</td>
            <td>{client(hello => yesNo(hello.offers_pre_shared_key))}</td>
            <td></td>
          </tr>
          <tr>
            <td className="text-nowrap">Compression Method</td>
            <td></td>
            <td>
              {server(hello => hello.compression_method === 0 ? "null (none)" :
                  <span className="text-danger" title="TLS compression enables the CRIME attack.">{hello.compression_method}</span>)}
            </td>
          </tr>
          </tbody>
        </table>
      </React.Fragment>
  )

}
