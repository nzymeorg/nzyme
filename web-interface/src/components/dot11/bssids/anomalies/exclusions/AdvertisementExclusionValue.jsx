import React from "react";
import AutomaticDot11MacAddressLink from "../../../../shared/context/macs/AutomaticDot11MacAddressLink";
import AccessPointFingerprint from "../../../fingerprints/AccessPointFingerprint";

export default function AdvertisementExclusionValue({exclusion}) {

  if (exclusion.bssid) {
    return <AutomaticDot11MacAddressLink mac={exclusion.bssid.mac.address}
                                         type={exclusion.bssid.type}
                                         addressWithContext={exclusion.bssid.mac} />
  }

  return <AccessPointFingerprint fingerprint={exclusion.fingerprint} shortened={true} />

}
