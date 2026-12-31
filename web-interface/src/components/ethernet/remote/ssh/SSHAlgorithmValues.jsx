import React from "react";
import {NOT_AVAILABLE} from "../shared/RemoteValues";
import FullCopy from "../../../shared/FullCopy";

// The names ssh-keygen prints for key types.
const KEY_TYPE_NAMES = {
  "ssh-rsa": "RSA",
  "ssh-dss": "DSA",
  "ssh-ed25519": "ED25519",
  "ssh-ed448": "ED448",
  "sk-ssh-ed25519@openssh.com": "ED25519-SK"
};

const keyTypeName = (keyType) => {
  if (KEY_TYPE_NAMES[keyType]) {
    return KEY_TYPE_NAMES[keyType];
  }

  if (keyType.startsWith("ecdsa-sha2-")) {
    return "ECDSA";
  }

  return keyType.startsWith("sk-ecdsa-sha2-") ? "ECDSA-SK" : keyType;
}

// Algorithms are negotiated per direction and are the same in both in nearly every session.
export function SSHDirectionalAlgorithm({clientToServer, serverToClient, missing}) {
  if (!clientToServer && !serverToClient) {
    return missing ? missing : NOT_AVAILABLE;
  }

  if (clientToServer === serverToClient) {
    return clientToServer;
  }

  const none = missing ? missing : NOT_AVAILABLE;

  return (
      <React.Fragment>
        {clientToServer ? clientToServer : none} (client to server),{" "}
        {serverToClient ? serverToClient : none} (server to client)
      </React.Fragment>
  )
}

export function SSHShortHostKey({hostKey}) {
  if (!hostKey) {
    return NOT_AVAILABLE;
  }

  const name = keyTypeName(hostKey.key_type);

  return <FullCopy shortValue={hostKey.bits ? name + " " + hostKey.bits : name} fullValue={hostKey.key_type} />
}
