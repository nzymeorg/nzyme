import React, {useContext, useEffect, useMemo, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import {toast} from "react-toastify";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import {UserContext} from "../../../../App";
import {dot11FrequencyToChannel, userHasPermission} from "../../../../util/Tools";
import usePageTitle from "../../../../util/UsePageTitle";
import ApiRoutes from "../../../../util/ApiRoutes";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import PageActions, {PageAction} from "../../../shared/PageActions";
import AutomaticDot11MacAddressLink from "../../../shared/context/macs/AutomaticDot11MacAddressLink";
import PivotLink from "../../../shared/PivotLink";
import SignalStrength from "../../../shared/SignalStrength";
import {Absolute} from "../../../shared/timerange/TimeRange";
import Dot11Service from "../../../../services/Dot11Service";
import FrameSignalChart, {frameSignalChartKey} from "../../signal/FrameSignalChart";
import {FrameSignalInvestigationContext} from "../../signal/FrameSignalInvestigation";
import FrameSignalChartNotes, {frameSignalChartTitle} from "../../signal/FrameSignalChartNotes";
import {macFilter} from "../../../ethernet/assets/details/AssetProfileHelpers";
import {discoAnomalySignalTimeRange} from "../../disco/signal/DiscoSignalLinks";
import {CHANNEL_SWITCH_SIGNAL_INVESTIGATION} from "../ChannelSwitchSignalInvestigation";
import {channelSwitchAnnouncementsLink, channelSwitchSignalLink} from "../ChannelSwitchSignalLinks";
import {channelSwitchFrameTypeToName, channelSwitchOutcomeToName} from "../ChannelSwitchNames";
import ChannelSwitchAnnouncements from "../ChannelSwitchAnnouncements";
import {
  CHANNEL_SWITCH_ANOMALY_TYPES,
  channelSwitchAnomalyTitle,
  channelSwitchAnomalyTypesOf,
  channelSwitchAnomalyTypeToName
} from "./ChannelSwitchAnomalyTypes";

const dot11Service = new Dot11Service();

const EVIDENCE_MARGIN_SECONDS = 60;

export default function ChannelSwitchAnomalyDetailsPage() {

  const {id} = useParams();

  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);

  const [announcement, setAnnouncement] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [signalAnalysis, setSignalAnalysis] = useState(null);

  const [revision, setRevision] = useState(new Date());
  const [deleted, setDeleted] = useState(false);

  usePageTitle(announcement
      ? "Channel Switch Anomaly: " + channelSwitchAnomalyTitle(announcement) : "Channel Switch Anomaly");

  useEffect(() => {
    let active = true;

    setAnnouncement(null);
    setLoadError(null);
    dot11Service.findChannelSwitch(id, organizationId, tenantId,
        (response) => active && setAnnouncement(response),
        (error) => active && setLoadError(error));

    return () => {
      active = false;
    }
  }, [id, organizationId, tenantId, revision]);

  const tapUuid = announcement ? announcement.tap_uuid : null;
  const bssid = announcement ? announcement.bssid.mac.address : null;
  const timestamp = announcement ? announcement.timestamp : null;

  // Reports are written up to ten seconds after a frame was captured.
  const evidenceTimeRange = useMemo(() => {
    if (!timestamp) {
      return null;
    }

    return Absolute(
        moment(timestamp).subtract(EVIDENCE_MARGIN_SECONDS, "seconds").toDate(),
        moment(timestamp).add(EVIDENCE_MARGIN_SECONDS + 10, "seconds").toDate()
    );
  }, [timestamp]);

  const signalTimeRange = useMemo(() => {
    if (!timestamp) {
      return null;
    }

    return discoAnomalySignalTimeRange(timestamp, timestamp);
  }, [timestamp]);

  const evidenceBssids = useMemo(() => bssid ? [bssid] : null, [bssid]);
  const evidenceTaps = useMemo(() => tapUuid ? [tapUuid] : null, [tapUuid]);

  useEffect(() => {
    setSignalAnalysis(null);

    if (!signalTimeRange || !bssid) {
      return;
    }

    let active = true;
    dot11Service.getFrameSignalCharts(CHANNEL_SWITCH_SIGNAL_INVESTIGATION.apiPath, organizationId, tenantId,
        signalTimeRange, macFilter("bssid", bssid), [tapUuid], null,
        (response) => active && setSignalAnalysis(response),
        () => active && setSignalAnalysis(null));

    return () => {
      active = false;
    }
  }, [organizationId, tenantId, signalTimeRange, bssid, tapUuid]);

  const isAnomaly = Boolean(announcement) && channelSwitchAnomalyTypesOf(announcement).length > 0;

  const onDelete = (e) => {
    e.preventDefault();

    if (!confirm(isAnomaly ? "Really delete this anomaly? This deletes its announcement."
        : "Really delete this announcement?")) {
      return;
    }

    dot11Service.deleteChannelSwitch(id, organizationId, tenantId, () => {
      toast.success(isAnomaly ? "Anomaly deleted." : "Announcement deleted.");
      setDeleted(true);
    });
  }

  if (deleted) {
    return <Navigate to={ApiRoutes.DOT11.CHANNEL_SWITCHES.ANOMALIES.INDEX} />
  }

  if (loadError) {
    return (
        <div className="alert alert-warning">
          {loadError.response && loadError.response.status === 404
              ? "Anomaly not found." : "The anomaly could not be loaded."}{" "}
          <Link to={ApiRoutes.DOT11.CHANNEL_SWITCHES.ANOMALIES.INDEX}>Back to Anomalies</Link>
        </div>
    )
  }

  if (!announcement) {
    return <LoadingSpinner />
  }

  const types = channelSwitchAnomalyTypesOf(announcement);
  const known = types.filter((type) => CHANNEL_SWITCH_ANOMALY_TYPES[type]);
  const name = channelSwitchAnomalyTitle(announcement);

  const channel = (frequency, fallback) => {
    if (!frequency) {
      return fallback;
    }

    return dot11FrequencyToChannel(frequency) + " (" + numeral(frequency).format("0,0") + " MHz)";
  }

  const signalPivot = (
      <PivotLink to={channelSwitchSignalLink([bssid], signalTimeRange)}
                 title="Signal strength investigation of this BSSID"
                 icon={true}
                 className="ms-1 small" />
  );

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.OVERVIEW}>WiFi</Link></li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.DOT11.CHANNEL_SWITCHES.INDEX}>Channel Switches</Link>
                </li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.DOT11.CHANNEL_SWITCHES.ANOMALIES.INDEX}>Anomalies</Link>
                </li>
                <li className="breadcrumb-item active" aria-current="page">{name}</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-8">
            <h1>{name}</h1>
          </div>

          <div className="col-4 text-end">
            <PageActions back={ApiRoutes.DOT11.CHANNEL_SWITCHES.ANOMALIES.INDEX}>
              {userHasPermission(user, "dot11_monitoring_manage") ?
                  <PageAction onClick={onDelete} danger={true}>
                    {isAnomaly ? "Delete Anomaly" : "Delete Announcement"}
                  </PageAction> : null}
            </PageActions>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="What Happened"
                                       refreshAction={() => setRevision(new Date())}
                                       helpLink={known.length === 1 ? CHANNEL_SWITCH_ANOMALY_TYPES[known[0]].helpLink
                                           : "https://go.nzyme.org/channel-switches-anomalies"} />

                {types.length === 0 ?
                    <p className="mb-0">Nzyme found no anomaly in this announcement.</p> : null}

                {types.map((type, i) => {
                  const texts = CHANNEL_SWITCH_ANOMALY_TYPES[type];

                  return (
                      <div className={i === 0 ? null : "mt-3"} key={type}>
                        {types.length > 1 ? <h6>{channelSwitchAnomalyTypeToName(type)}</h6> : null}

                        {texts ?
                            <React.Fragment>
                              <p>{texts.observed(announcement)}</p>
                              <p className="mb-0">{texts.meaning}</p>
                            </React.Fragment>
                            : <p className="mb-0">This version of the web interface does not know this anomaly type.</p>}
                      </div>
                  )
                })}
              </div>
            </div>

            {known.length > 0 ?
                <div className="card mt-3">
                  <div className="card-body">
                    <CardTitleWithControls title="Possible False Positives" />

                    {known.map((type, i) => {
                      const falsePositives = CHANNEL_SWITCH_ANOMALY_TYPES[type].falsePositives;

                      return (
                          <div className={i === 0 ? null : "mt-3"} key={type}>
                            {known.length > 1 ? <h6>{channelSwitchAnomalyTypeToName(type)}</h6> : null}

                            {falsePositives.length === 0 ?
                                <p className="mb-0">No harmless cause is known for this anomaly.</p>
                                : <ul className="mb-0">
                                  {falsePositives.map((falsePositive, j) => <li key={j}>{falsePositive}</li>)}
                                </ul>}
                          </div>
                      )
                    })}
                  </div>
                </div> : null}
          </div>

          <div className="col-xl-12 col-xxl-6 mt-3 mt-xxl-0">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Details"
                                       helpLink="https://go.nzyme.org/channel-switches-anomalies-details" />

                <dl className="mb-0">
                  <dt>BSSID</dt>
                  <dd>
                    <AutomaticDot11MacAddressLink mac={announcement.bssid.mac.address}
                                                  type={announcement.bssid.type}
                                                  addressWithContext={announcement.bssid.mac}
                                                  filterElement={signalPivot} />
                  </dd>
                  <dt>Monitored Network</dt>
                  <dd>
                    {announcement.monitored_network_uuid ?
                        (userHasPermission(user, "dot11_monitoring_manage") ?
                            <Link to={ApiRoutes.DOT11.MONITORING.SSID_DETAILS(announcement.monitored_network_uuid)}>
                              {announcement.monitored_network_ssid}
                            </Link>
                            : <span className="text-break">{announcement.monitored_network_ssid}</span>)
                        : <span className="text-muted">None</span>}
                  </dd>
                  <dt>Recorded by Tap</dt>
                  <dd>{announcement.tap_name ? announcement.tap_name : <span className="text-muted">Unknown</span>}</dd>
                  <dt>Time</dt>
                  <dd title={moment(announcement.timestamp).fromNow()}>{moment(announcement.timestamp).format()}</dd>
                  <dt>Recorded Frames</dt>
                  <dd>{numeral(announcement.frame_count).format("0,0")}</dd>
                  <dt>Frame Type</dt>
                  <dd>{channelSwitchFrameTypeToName(announcement.frame_type)}</dd>
                  <dt>Channel</dt>
                  <dd>{channel(announcement.frequency, <span className="text-muted">Unknown</span>)}</dd>
                  <dt>Announced Channel</dt>
                  <dd>{channel(announcement.new_frequency, announcement.new_channel)}</dd>
                  <dt>Countdown</dt>
                  <dd>
                    {announcement.count_min === announcement.count_max ? announcement.count_max
                        : announcement.count_max + " to " + announcement.count_min}
                  </dd>
                  <dt>Peak Rate</dt>
                  <dd>{numeral(announcement.peak_frames_per_second).format("0,0")}/s</dd>
                  <dt>Signal Strength</dt>
                  <dd>
                    {announcement.signal_strength_average === null
                    || announcement.signal_strength_average === undefined
                        ? <span className="text-muted">Unknown</span>
                        : <SignalStrength strength={announcement.signal_strength_average} />}
                  </dd>
                  <dt>Outcome</dt>
                  <dd className="mb-0">
                    {announcement.outcome ? channelSwitchOutcomeToName(announcement.outcome)
                        : <span className="text-muted">Pending</span>}
                  </dd>
                </dl>
              </div>
            </div>
          </div>
        </div>

        {signalAnalysis && signalAnalysis.charts.length > 0 ?
            <div className="row mt-3">
              <div className="col-md-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Signal Strength"
                                           timeRange={signalTimeRange}
                                           internalLink={channelSwitchSignalLink([bssid], signalTimeRange)}
                                           helpLink="https://go.nzyme.org/signal-investigation-evidence" />

                    {signalAnalysis.charts.map((chart, i) => {
                      return (
                          <div className={i === 0 ? null : "mt-4"} key={frameSignalChartKey(chart)}>
                            <h6 className="mb-0">{frameSignalChartTitle(chart)}</h6>

                            <FrameSignalInvestigationContext.Provider value={CHANNEL_SWITCH_SIGNAL_INVESTIGATION}>
                              <FrameSignalChart chart={chart}
                                                sources={signalAnalysis.sources}
                                                threshold={signalAnalysis.threshold}
                                                bucketSeconds={signalAnalysis.bucket_seconds}
                                                timeRange={signalTimeRange} />

                              <FrameSignalChartNotes chart={chart}
                                                     charts={signalAnalysis}
                                                     sources={signalAnalysis.sources} />
                            </FrameSignalInvestigationContext.Provider>
                          </div>
                      )
                    })}
                  </div>
                </div>
              </div>
            </div> : null}

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Announcements"
                                       timeRange={evidenceTimeRange}
                                       internalLink={channelSwitchAnnouncementsLink(macFilter("bssid", bssid), evidenceTimeRange)}
                                       helpLink="https://go.nzyme.org/channel-switches-recording" />

                <p className="text-muted">
                  The tap recorded these announcements for this BSSID from one minute before to one minute
                  after {isAnomaly ? "the anomaly" : "this announcement"}.
                </p>

                <ChannelSwitchAnnouncements timeRange={evidenceTimeRange}
                                            bssids={evidenceBssids}
                                            taps={evidenceTaps} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
