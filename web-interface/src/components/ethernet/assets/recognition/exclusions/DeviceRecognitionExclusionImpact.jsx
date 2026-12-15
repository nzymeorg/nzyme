import React from "react";
import numeral from "numeral";
import EthernetMacAddress from "../../../../shared/context/macs/EthernetMacAddress";

export default function DeviceRecognitionExclusionImpact({impact}) {

  if (!impact) {
    return null;
  }

  const checked = impact.limited ?
    "Only the " + numeral(impact.checked_limit).format("0,0") + " most recently seen assets were checked." : null;

  if (impact.matching_assets === 0) {
    return (
      <div className="alert alert-secondary mb-0">
        No known asset matches these criteria. The exclusion covers assets that are discovered later.
        {checked ? " " + checked : null}
      </div>
    )
  }

  return (
    <div className="alert alert-info mb-0">
      <p>
        Covers <strong>{numeral(impact.matching_assets).format("0,0")}</strong>{' '}
        {impact.matching_assets === 1 ? "asset that is" : "assets that are"} already known:
      </p>

      <ul className={checked ? "" : "mb-0"}>
        {impact.assets.map((a) => {
          return (
            <li key={a.uuid}>
              <EthernetMacAddress addressWithContext={a.mac} withAssetName withAssetLink />
            </li>
          )
        })}
        {impact.assets.length < impact.matching_assets ?
          <li className="text-muted">
            and {numeral(impact.matching_assets - impact.assets.length).format("0,0")} more
          </li> : null}
      </ul>

      {checked ? <p className="mb-0">{checked}</p> : null}
    </div>
  )

}
