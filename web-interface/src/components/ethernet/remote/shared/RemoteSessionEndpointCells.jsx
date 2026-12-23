import React from "react";
import L4Address from "../../shared/L4Address";
import FilterValueIcon from "../../../shared/filtering/FilterValueIcon";
import InternalAddressOnlyWrapper from "../../shared/InternalAddressOnlyWrapper";
import EthernetMacAddress from "../../../shared/context/macs/EthernetMacAddress";

export default function RemoteSessionEndpointCells({address, side, hidePort, fields, setFilters}) {

  const filter = (field, value) => {
    return <FilterValueIcon setFilters={setFilters} fields={fields} field={field} value={value} />
  }

  return (
      <React.Fragment>
        <td>
          <L4Address address={address}
                     hidePort={hidePort === undefined ? side === "client" : hidePort}
                     filterElement={address ? filter(side + "_address", address.address) : null} />
        </td>
        <td>
          <InternalAddressOnlyWrapper
              address={address}
              inner={address ? <EthernetMacAddress addressWithContext={address.mac}
                                                   filterElement={address.mac ? filter(side + "_mac", address.mac.address) : null}
                                                   withAssetLink withAssetName /> : null} />
        </td>
      </React.Fragment>
  )

}
