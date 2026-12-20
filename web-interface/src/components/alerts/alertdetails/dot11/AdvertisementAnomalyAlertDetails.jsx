import React from "react";
import {Link} from "react-router-dom";
import numeral from "numeral";
import ApiRoutes from "../../../../util/ApiRoutes";
import {ADVERTISEMENT_ANOMALY_TYPES} from "../../../dot11/bssids/anomalies/AdvertisementAnomalyTypes";
import {advertisementAnomaliesLink} from "../../../dot11/bssids/anomalies/AdvertisementAnomalyLinks";
import {Absolute} from "../../../shared/timerange/TimeRange";
import PivotLink from "../../../shared/PivotLink";
import TapLink from "../../../shared/taps/TapLink";
import moment from "moment";

const MINUTES_BEFORE = 10;
const MINUTES_AFTER = 5;

function AdvertisementAnomalyAlertDetails(props) {

  const alert = props.alert;
  const attributes = alert.attributes;

  const type = ADVERTISEMENT_ANOMALY_TYPES[attributes.anomaly_type];
  const timeRange = Absolute(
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
                  <dt>Anomaly</dt>
                  <dd>
                    <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.ANOMALIES.DETAILS(attributes.anomaly_uuid)}>
                      {type ? type.name : attributes.anomaly_title}
                    </Link>
                  </dd>
                  {attributes.bssid ?
                      <React.Fragment>
                        <dt>Affected BSSID</dt>
                        <dd>
                          <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DETAILS(attributes.bssid)}>{attributes.bssid}</Link>
                        </dd>
                        <dt>Advertised SSIDs When the Alert Was Raised</dt>
                        <dd>
                          {attributes.ssid_count ? numeral(attributes.ssid_count).format("0,0")
                              : <span className="text-muted">Unknown</span>}
                        </dd>
                      </React.Fragment> : null}
                  <dt>Recorded by Tap</dt>
                  <dd>
                    {attributes.tap_name ? <TapLink uuid={attributes.tap_id} name={attributes.tap_name} icon={true} />
                        : <span className="text-muted">Unknown</span>}
                  </dd>
                  <dt>{attributes.bssid ? "Anomalies of This Type for This BSSID" : "Anomalies of This Type"}</dt>
                  <dd>
                    <PivotLink to={advertisementAnomaliesLink(attributes.bssid, attributes.anomaly_type, timeRange)}>
                      Anomalies
                    </PivotLink>
                  </dd>
                </dl>

                {type ? <p className="mb-0 mt-2">{type.meaning}</p> : null}
              </div>
            </div>
          </div>

          {type ?
              <div className="col-md-6">
                <div className="card">
                  <div className="card-body">
                    <h3>Possible false-positives</h3>

                    <p>
                      These circumstances can lead to false-positive alerts of this type:
                    </p>

                    <ul className="mb-0">
                      {type.falsePositives.map((falsePositive, i) => <li key={i}>{falsePositive}</li>)}
                    </ul>
                  </div>
                </div>
              </div> : null}
        </div>
      </React.Fragment>
  )

}

export default AdvertisementAnomalyAlertDetails;
