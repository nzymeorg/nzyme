import React from "react";
import {Link} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import ApiRoutes from "../../../../util/ApiRoutes";
import {Absolute, Presets} from "../../../shared/timerange/TimeRange";
import PivotLink from "../../../shared/PivotLink";
import TapLink from "../../../shared/taps/TapLink";
import {banditSourceToName} from "../../../dot11/bandits/BanditSources";
import {banditDetectionsLink} from "../../../dot11/bandits/BanditLinks";

const MINUTES_BEFORE = 10;
const MINUTES_AFTER = 5;

const sourceOf = (attributes) => {
  if (attributes.bandit_source) {
    return banditSourceToName(attributes.bandit_source);
  }

  // Alerts raised before bandits had a source.
  return attributes.bandit_is_custom === "true" ? "Custom" : "Built-In";
}

function BanditContactAlertDetails(props) {

  const alert = props.alert;
  const attributes = alert.attributes;

  const limitReached = attributes.limit_reached === "true";
  const timeRange = limitReached ? Presets.ALL_TIME : Absolute(
      moment(alert.created_at).subtract(MINUTES_BEFORE, "minutes").toDate(),
      moment(alert.last_seen).add(MINUTES_AFTER, "minutes").toDate()
  );

  return (
      <React.Fragment>
        <div className="row mt-3">
          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <h3>Details</h3>
                <dl>
                  <dt>Bandit</dt>
                  <dd className="text-break">{attributes.bandit_name} ({sourceOf(attributes)})</dd>
                  <dt>Bandit Description</dt>
                  <dd className="text-break">
                    {attributes.bandit_description ? attributes.bandit_description
                        : <span className="text-muted">No description.</span>}
                  </dd>
                  {limitReached ?
                      <React.Fragment>
                        <dt>Detections Held by the Tap</dt>
                        <dd>{numeral(attributes.detection_limit).format("0,0")}</dd>
                      </React.Fragment>
                      : <React.Fragment>
                        <dt>BSSID</dt>
                        <dd>
                          <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DETAILS(attributes.bssid)}>{attributes.bssid}</Link>
                        </dd>
                      </React.Fragment>}
                  {attributes.device_id && !limitReached ?
                      <React.Fragment>
                        <dt>Device Name</dt>
                        <dd className="text-break">
                          {attributes.device_name ? <bdi>{attributes.device_name}</bdi>
                              : <span className="text-muted">None</span>}
                        </dd>
                        <dt>Device ID</dt>
                        <dd className="text-break"><bdi>{attributes.device_id}</bdi></dd>
                      </React.Fragment> : null}
                  {attributes.rule_id && !limitReached ?
                      <React.Fragment>
                        <dt>Matched Rule</dt>
                        <dd className="text-break">{attributes.rule_id}</dd>
                      </React.Fragment> : null}
                  {attributes.fingerprint && !limitReached ?
                      <React.Fragment>
                        <dt>Fingerprint</dt>
                        <dd className="text-break">{attributes.fingerprint}</dd>
                      </React.Fragment> : null}
                  {attributes.tap_name ?
                      <React.Fragment>
                        <dt>Recorded by Tap</dt>
                        <dd><TapLink uuid={attributes.tap_uuid} name={attributes.tap_name} icon={true} /></dd>
                      </React.Fragment> : null}
                  {attributes.detection_uuid && !limitReached ?
                      <React.Fragment>
                        <dt>Detection</dt>
                        <dd>
                          <Link to={ApiRoutes.DOT11.BANDITS.DETECTION_DETAILS(attributes.detection_uuid)}>
                            Detected Bandit
                          </Link>
                        </dd>
                      </React.Fragment> : null}
                  {attributes.bandit_source && attributes.bandit_id ?
                      <React.Fragment>
                        <dt>Detections of This Bandit</dt>
                        <dd>
                          <PivotLink to={banditDetectionsLink(attributes.bandit_source, attributes.bandit_id, timeRange)}>
                            Detected Bandits
                          </PivotLink>
                        </dd>
                      </React.Fragment> : null}
                </dl>

                <p className="mb-0 mt-2">
                  {limitReached ?
                      "A tap holds the highest number of detections of this bandit that it keeps, and all of "
                      + "them were seen within the last hour. It does not record new BSSIDs or devices of the "
                      + "bandit until some are not seen for an hour or are deleted. This many detections can "
                      + "come from forged frames."
                      : "A known WiFi attack platform, called a bandit, was detected in range."}
                </p>
              </div>
            </div>
          </div>

          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <h3>Possible false-positives</h3>

                <p>
                  These circumstances can lead to false-positive alerts of this type:
                </p>

                <ul className="mb-0">
                  <li>
                    Another device can have the same fingerprint, SSID or hardware vendor as the attack platform.
                    An exclusion keeps such a BSSID from being detected.
                  </li>
                  <li>A rule of the bandit definition can be too broad.</li>
                </ul>
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}

export default BanditContactAlertDetails;
