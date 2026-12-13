import React from "react";
import {Link} from "react-router-dom";
import PivotLink from "../../shared/PivotLink";
import accessPointsOfFingerprintLink from "./accessPointsOfFingerprintLink";

// A link that navigates away from an open Bootstrap modal leaves its backdrop behind, so there it only opens a new tab.
export default function AccessPointFingerprint({fingerprint, resolution = "HIGH", timeRange, newTabOnly = false}) {
  const link = accessPointsOfFingerprintLink(resolution, fingerprint, timeRange);
  const title = "Access points with this fingerprint";

  return (
      <React.Fragment>
        <span className="machine-data text-break">{fingerprint}</span>
        {newTabOnly ?
            <Link to={link} target="_blank" rel="noreferrer" className="pivot-link-external-icon ms-2 small"
                  title={title + " in new window"} aria-label={title + " in new tab"}>
              <i className="fa-solid fa-arrow-up-right-from-square" />
            </Link>
            : <PivotLink to={link} title={title} className="ms-2 small" icon={true} />}
      </React.Fragment>
  )
}
