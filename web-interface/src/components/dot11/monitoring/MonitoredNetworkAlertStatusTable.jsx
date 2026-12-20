import {Link} from "react-router-dom";
import React from "react";
import MonitoredNetworkSingleAlertStatus from "./MonitoredNetworkSingleAlertStatus";
import HelpBubble from "../../misc/HelpBubble";
import LoadingSpinner from "../../misc/LoadingSpinner";
import AlertEnabledTrigger from "./AlertEnabledTrigger";
import ApiRoutes from "../../../util/ApiRoutes";
import {channelSwitchMonitorRuleToName} from "../channelswitches/ChannelSwitchNames";

const channelSwitchWarning = (ssid) => {
  const disabled = ssid.channel_switch_disabled_rules;
  if (!disabled || disabled.length === 0) {
    return null;
  }

  return "No active alerts. Some detection methods are disabled: "
      + disabled.map(channelSwitchMonitorRuleToName).join(", ") + ".";
}

const nothingToCompare = (ssid) => {
  return ssid.is_enabled && ssid.enabled_unexpected_country && !ssid.status_unexpected_country
      && Array.isArray(ssid.countries) && ssid.countries.length === 0;
}

function MonitoredNetworkAlertStatusTable(props) {

  const ssid = props.ssid;
  const renderControls = props.renderControls;
  const bumpRevision = props.bumpRevision;

  if (!ssid) {
    return <LoadingSpinner />
  }

  return (
      <table className="table table-sm table-hover table-striped mb-0">
        <thead>
        <tr>
          <th>Type</th>
          <th>Status</th>
          {renderControls ? <React.Fragment><th>&nbsp;</th><th>&nbsp;</th></React.Fragment> : null}
        </tr>
        </thead>
          <tbody>
          <tr>
              <td>Expected BSSIDs / Access Points <HelpBubble
                  link="https://go.nzyme.org/wifi-network-monitoring-bssids"/></td>
              <td><MonitoredNetworkSingleAlertStatus ssid={ssid} parameter="unexpected_bssid"/></td>
              {renderControls ?
                  <React.Fragment>
                      <td><AlertEnabledTrigger ssid={ssid} parameter="unexpected_bssid" bumpRevision={bumpRevision}/>
                      </td>
                      <td><span className="text-muted">n/a</span></td>
                  </React.Fragment> : null}
          </tr>
          <tr>
              <td>Expected Fingerprints <HelpBubble
                  link="https://go.nzyme.org/wifi-network-monitoring-fingerprints"/></td>
              <td><MonitoredNetworkSingleAlertStatus ssid={ssid} parameter="unexpected_fingerprint"/></td>
              {renderControls ?
                  <React.Fragment>
                      <td><AlertEnabledTrigger ssid={ssid} parameter="unexpected_fingerprint"
                                               bumpRevision={bumpRevision}/></td>
                      <td><span className="text-muted">n/a</span></td>
                  </React.Fragment> : null}
          </tr>
          <tr>
              <td>Expected Channels <HelpBubble link="https://go.nzyme.org/wifi-network-monitoring-channels"/></td>
              <td><MonitoredNetworkSingleAlertStatus ssid={ssid} parameter="unexpected_channel"/></td>
              {renderControls ?
                  <React.Fragment>
                      <td><AlertEnabledTrigger ssid={ssid} parameter="unexpected_channel" bumpRevision={bumpRevision}/>
                      </td>
                      <td><span className="text-muted">n/a</span></td>
                  </React.Fragment> : null}
          </tr>
          <tr>
              <td>Expected Security Suites <HelpBubble
                  link="https://go.nzyme.org/wifi-network-monitoring-security-suites"/></td>
              <td><MonitoredNetworkSingleAlertStatus ssid={ssid} parameter="unexpected_security_suites"/></td>
              {renderControls ?
                  <React.Fragment>
                      <td><AlertEnabledTrigger ssid={ssid} parameter="unexpected_security_suites"
                                               bumpRevision={bumpRevision}/></td>
                      <td><span className="text-muted">n/a</span></td>
                  </React.Fragment> : null}
          </tr>
          <tr>
              <td>Expected Country Codes <HelpBubble
                  link="https://go.nzyme.org/wifi-network-monitoring-country-codes"/></td>
              <td>
                  {nothingToCompare(ssid) ? <span className="text-muted">No expected country codes.</span>
                      : <MonitoredNetworkSingleAlertStatus ssid={ssid} parameter="unexpected_country"/>}
              </td>
              {renderControls ?
                  <React.Fragment>
                      <td><AlertEnabledTrigger ssid={ssid} parameter="unexpected_country" bumpRevision={bumpRevision}/>
                      </td>
                      <td><span className="text-muted">n/a</span></td>
                  </React.Fragment> : null}
          </tr>
          <tr>
              <td>Expected Signal Track <HelpBubble link="https://go.nzyme.org/wifi-network-monitoring-signal-tracks"/>
              </td>
              <td><MonitoredNetworkSingleAlertStatus ssid={ssid} parameter="unexpected_signal_tracks"/>{' '}</td>
              {renderControls ?
                  <React.Fragment>
                      <td><AlertEnabledTrigger ssid={ssid} parameter="unexpected_signal_tracks"
                                               bumpRevision={bumpRevision}/></td>
                      <td><Link to={ApiRoutes.DOT11.MONITORING.SIGNAL_TRACK_CONFIGURATION(ssid.uuid)}>Configure</Link></td>
                  </React.Fragment> : null}
          </tr>
          <tr>
              <td>Disconnection Anomalies <HelpBubble
                  link="https://go.nzyme.org/wifi-network-monitoring-disco-anomalies"/></td>
              <td><MonitoredNetworkSingleAlertStatus ssid={ssid} parameter="disco_monitor"/>{' '}
              </td>
              {renderControls ?
                  <React.Fragment>
                      <td><AlertEnabledTrigger ssid={ssid} parameter="disco_monitor" bumpRevision={bumpRevision}/></td>
                      <td><Link to={ApiRoutes.DOT11.MONITORING.DISCO.CONFIGURATION(ssid.uuid)}>Configure</Link></td>
                  </React.Fragment> : null}
          </tr>
          <tr>
              <td>Channel Switch Announcement Anomalies <HelpBubble
                  link="https://go.nzyme.org/wifi-network-monitoring-channel-switches"/></td>
              <td><MonitoredNetworkSingleAlertStatus ssid={ssid}
                                                     parameter="channel_switch_monitor"
                                                     warningTitle={channelSwitchWarning(ssid)} />{' '}
              </td>
              {renderControls ?
                  <React.Fragment>
                      <td><AlertEnabledTrigger ssid={ssid} parameter="channel_switch_monitor" bumpRevision={bumpRevision}/></td>
                      <td><Link to={ApiRoutes.DOT11.MONITORING.CHANNEL_SWITCH_CONFIGURATION(ssid.uuid)}>Configure</Link></td>
                  </React.Fragment> : null}
          </tr>
          <tr>
              <td>BSSID on Multiple Channels <HelpBubble
                  link="https://go.nzyme.org/wifi-network-monitoring-multiple-channels"/></td>
              <td><MonitoredNetworkSingleAlertStatus ssid={ssid} parameter="multiple_channels"/>{' '}</td>
              {renderControls ?
                  <React.Fragment>
                      <td><AlertEnabledTrigger ssid={ssid} parameter="multiple_channels" bumpRevision={bumpRevision}/></td>
                      <td><span className="text-muted">n/a</span></td>
                  </React.Fragment> : null}
          </tr>
          <tr>
              <td>Similar SSIDs <HelpBubble link="https://go.nzyme.org/wifi-network-monitoring-similar-ssids"/></td>
              <td><MonitoredNetworkSingleAlertStatus ssid={ssid} parameter="similar_ssids"/>{' '}
              </td>
              {renderControls ?
                  <React.Fragment>
                      <td><AlertEnabledTrigger ssid={ssid} parameter="similar_ssids" bumpRevision={bumpRevision}/></td>
                      <td><Link to={ApiRoutes.DOT11.MONITORING.SIMILAR_SSID_CONFIGURATION(ssid.uuid)}>Configure</Link></td>
                  </React.Fragment> : null}
          </tr>
          <tr>
              <td>Restricted SSID Substrings <HelpBubble
                  link="https://go.nzyme.org/wifi-network-monitoring-restricted-substrings"/></td>
              <td><MonitoredNetworkSingleAlertStatus ssid={ssid} parameter="restricted_ssid_substrings"/>{' '}
              </td>
              {renderControls ?
                  <React.Fragment>
                      <td><AlertEnabledTrigger ssid={ssid} parameter="restricted_ssid_substrings"
                                               bumpRevision={bumpRevision}/></td>
                      <td><Link
                          to={ApiRoutes.DOT11.MONITORING.RESTRICTED_SUBSTRINGS_CONFIGURATION(ssid.uuid)}>Configure</Link>
                      </td>
                  </React.Fragment> : null}
          </tr>


          <tr>
              <td>Allowed Clients <HelpBubble
                  link="https://go.nzyme.org/wifi-client-monitoring"/></td>
              <td><MonitoredNetworkSingleAlertStatus ssid={ssid}
                                                     parameter="unapproved_client"
                                                     disabledTitle={"Monitoring or event generation is disabled."} />{' '}
              </td>
              {renderControls ?
                  <React.Fragment>
                      <td><span className="text-muted">n/a</span></td>
                      <td>
                          <Link to={ApiRoutes.DOT11.MONITORING.CLIENTS_CONFIGURATION(ssid.uuid)}>Configure</Link>
                      </td>
                  </React.Fragment> : null}
          </tr>


          </tbody>
      </table>
  )

}

export default MonitoredNetworkAlertStatusTable;