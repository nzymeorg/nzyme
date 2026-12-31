import React from "react";
import OfferedValues from "../../shared/OfferedValues";
import {NOT_AVAILABLE} from "../shared/RemoteValues";

const RECORDED_NAMES_PER_LIST = 64;

const sameList = (a, b) => a.length === b.length && a.every((name, i) => name === b[i]);

export default function SSHOfferedAlgorithms({client, server, negotiated}) {

  if (!client && !server) {
    return <div className="mb-0 alert alert-info">No algorithms were recorded for this session.</div>
  }

  const names = (list, chosen) => list ? <OfferedValues values={list} chosen={chosen} limit={RECORDED_NAMES_PER_LIST} /> : NOT_AVAILABLE;

  const row = (title, key) => {
    return (
        <tr key={key}>
          <td className="text-nowrap">{title}</td>
          <td>{names(client ? client[key] : null, negotiated[key])}</td>
          <td>{names(server ? server[key] : null, negotiated[key])}</td>
        </tr>
    )
  }

  const directional = (title, key) => {
    const clientToServer = key + "_client_to_server";
    const serverToClient = key + "_server_to_client";

    if ([client, server].every(side => !side || sameList(side[clientToServer], side[serverToClient]))) {
      return row(title, clientToServer);
    }

    return [
      row(title + ", Client to Server", clientToServer),
      row(title + ", Server to Client", serverToClient)
    ];
  }

  return (
      <table className="table table-sm table-hover table-striped mb-0">
        <thead>
        <tr>
          <th>Algorithms</th>
          <th style={{width: "43%"}}>Client</th>
          <th style={{width: "43%"}}>Server</th>
        </tr>
        </thead>
        <tbody>
        {row("Key Exchange", "kex")}
        {row("Host Key", "host_key")}
        {directional("Ciphers", "encryption")}
        {directional("MACs", "mac")}
        {directional("Compression", "compression")}
        </tbody>
      </table>
  )

}
