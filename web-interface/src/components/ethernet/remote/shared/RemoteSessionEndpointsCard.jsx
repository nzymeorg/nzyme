import React from "react";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import L4Address from "../../shared/L4Address";
import InternalAddressOnlyWrapper from "../../shared/InternalAddressOnlyWrapper";
import EthernetMacAddress from "../../../shared/context/macs/EthernetMacAddress";

export default function RemoteSessionEndpointsCard({session}) {

  const asset = (address) => {
    return <InternalAddressOnlyWrapper
        address={address}
        inner={address ? <EthernetMacAddress addressWithContext={address.mac} withAssetLink withAssetName /> : null} />
  }

  return (
      <div className="card">
        <div className="card-body">
          <CardTitleWithControls title="Session Source &amp; Destination" />

          <dl className="mb-0 recorded-values">
            <dt>Client Address</dt>
            <dd><L4Address full={true} address={session.client} hidePort={true} /></dd>
            <dt>Client Asset</dt>
            <dd>{asset(session.client)}</dd>
            <dt>Server Address</dt>
            <dd><L4Address full={true} address={session.server} /></dd>
            <dt>Server Asset</dt>
            <dd>{asset(session.server)}</dd>
          </dl>
        </div>
      </div>
  )

}
