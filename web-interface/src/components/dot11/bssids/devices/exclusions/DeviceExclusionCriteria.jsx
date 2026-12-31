import React from "react";
import {Link} from "react-router-dom";
import ApiRoutes from "../../../../../util/ApiRoutes";
import AutomaticDot11MacAddressLink from "../../../../shared/context/macs/AutomaticDot11MacAddressLink";

export function ExcludedDeviceDefinition({exclusion}) {

  if (!exclusion.definition_id) {
    return <span className="text-muted">All</span>
  }

  if (!exclusion.definition_available) {
    return <bdi>{exclusion.definition_name}</bdi>
  }

  return (
      <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.DETAILS(exclusion.definition_id)}>
        <bdi>{exclusion.definition_name}</bdi>
      </Link>
  )

}

export function ExcludedBssid({exclusion, filterElement}) {

  if (!exclusion.bssid) {
    return <span className="text-muted">All</span>
  }

  return <AutomaticDot11MacAddressLink mac={exclusion.bssid.mac.address}
                                       type={exclusion.bssid.type}
                                       addressWithContext={exclusion.bssid.mac}
                                       filterElement={filterElement} />

}
