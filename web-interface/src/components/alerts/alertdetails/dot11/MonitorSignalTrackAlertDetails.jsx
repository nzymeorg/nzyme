import React from "react";
import {dot11FrequencyToChannel} from "../../../../util/Tools";
import ApiRoutes from "../../../../util/ApiRoutes";
import Dot11MacAddress from "../../../shared/context/macs/Dot11MacAddress";
import PivotLink from "../../../shared/PivotLink";
import TapLink from "../../../shared/taps/TapLink";
import Channel from "../../../dot11/util/Channel";

function MonitorSignalTrackAlertDetails(props) {

  const alert = props.alert;

  return (
      <React.Fragment>
        <div className="row mt-3">
          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <h3>Details</h3>
                <dl>
                  <dt>Affected BSSID</dt>
                  <dd>
                    <Dot11MacAddress href={ApiRoutes.DOT11.NETWORKS.BSSIDS.DETAILS(alert.attributes.bssid)}
                                     address={alert.attributes.bssid}
                                     suffixElement={
                                       <PivotLink to={ApiRoutes.DOT11.NETWORKS.BSSIDS.TIMELIME(alert.attributes.bssid)}
                                                  title="Timeline of this BSSID"
                                                  className="ms-1 small"
                                                  icon={true} />
                                     } />
                  </dd>
                  <dt>Affected Channel</dt>
                  <dd>
                    <Channel channel={dot11FrequencyToChannel(alert.attributes.channel)}
                             frequency={alert.attributes.channel} />
                  </dd>
                  <dt>Recorded by Tap</dt>
                  <dd><TapLink uuid={alert.attributes.tap_id} name={alert.attributes.tap_name} /></dd>

                  <p className="mb-0 mt-2">
                    One of the monitored access points was recorded with multiple signal tracks at the same time, or
                    with more signal tracks than Nzyme follows. This might suggest that an attacker is spoofing the station, resulting in signals with
                    characteristics different from the legitimate station. Typically, these differences arise from
                    the distinct physical locations of the attacker and the authentic station.
                  </p>
                </dl>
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
                  <li>A station that sends some of its frames with another transmission power can be recorded with a
                    second track.</li>
                  <li>Strong reflections of the signal can be recorded as a second, weaker track.</li>
                  <li>A signal that keeps switching between two strengths can be recorded as two tracks at the same
                    time.</li>
                </ul>
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}

export default MonitorSignalTrackAlertDetails;