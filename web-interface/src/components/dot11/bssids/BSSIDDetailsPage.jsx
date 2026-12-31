import React, {useContext, useEffect, useState} from "react";
import {Link, useParams} from "react-router-dom";
import ApiRoutes from "../../../util/ApiRoutes";
import Dot11Service from "../../../services/Dot11Service";
import {TapContext} from "../../../App";
import LoadingSpinner from "../../misc/LoadingSpinner";
import moment from "moment/moment";
import BSSIDDetailsRows from "./BSSIDDetailsRows";
import SSIDAccessPointClients from "./ssids/SSIDAccessPointClients";
import BSSIDAdvertisementHistogram from "./BSSIDAdvertisementHistogram";
import BSSIDChannelUsageHistogram from "./BSSIDChannelUsageHistogram";
import DiscoPairsTable from "../disco/DiscoPairsTable";
import DiscoHistogram from "../disco/DiscoHistogram";
import ChannelSwitchAnnouncements from "../channelswitches/ChannelSwitchAnnouncements";
import DiscoAnomalies from "../disco/anomalies/DiscoAnomalies";
import {discoAnomaliesLink} from "../disco/signal/DiscoSignalLinks";
import AdvertisementAnomalies from "./anomalies/AdvertisementAnomalies";
import {advertisementAnomaliesLink} from "./anomalies/AdvertisementAnomalyLinks";
import BanditDetections from "../bandits/BanditDetections";
import RecognizedDevices from "./devices/RecognizedDevices";
import RecognizedAs from "./devices/RecognizedAs";
import {DEVICE_DEFINITIONS_HELP_LINKS} from "./devices/DeviceDefinitionLinks";
import {BANDITS_HELP_LINKS, banditDetectionsOfBssidLink} from "../bandits/BanditLinks";
import {disableTapSelector, enableTapSelector} from "../../misc/TapSelector";
import Dot11MacAddress from "../../shared/context/macs/Dot11MacAddress";
import MacAddressContextLine from "../../shared/context/macs/details/MacAddressContextLine";
import TapBasedSignalStrengthTable from "../../shared/TapBasedSignalStrengthTable";
import BSSIDSignalWaterfallChart from "./BSSIDSignalWaterfallChart";
import BSSIDSiblings from "./BSSIDSiblings";
import BSSIDFingerprints from "../fingerprints/BSSIDFingerprints";
import TrilaterationBuilding from "../../shared/floorplan/TrilaterationBuilding";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import {Presets} from "../../shared/timerange/TimeRange";
import ChannelSelector, {preferredFrequency} from "../util/ChannelSelector";
import usePageTitle from "../../../util/UsePageTitle";
import {BSSID_MENU_ITEMS} from "./BSSIDMenuItems";
import SectionMenuBar from "../../shared/SectionMenuBar";
import {toast} from "react-toastify";
import useCardTap from "../../shared/taps/useCardTap";
import CardTapSelector from "../../shared/taps/CardTapSelector";
import {useApplyTimeRange, useUrlTimeRange} from "../../shared/timerange/TimeRangeUrl";
import {filteredLink, macFilter} from "../../ethernet/assets/details/AssetProfileHelpers";

const dot11Service = new Dot11Service();

function BSSIDDetailsPage() {

  const {bssidParam} = useParams();

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [bssid, setBSSID] = useState(null);
  const [ssids, setSSIDs] = useState(null);

  const [ssidsTimeRange, setSsidsTimeRange] = useState(Presets.ALL_TIME);
  const [siblingsTimeRange, setSiblingsTimeRange] = useState(Presets.RELATIVE_HOURS_24);
  const [fingerprintsTimeRange, setFingerprintsTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24, "fingerprints");
  const [signalWaterfallTimeRange, setSignalWaterfallTimeRange] = useState(Presets.RELATIVE_HOURS_24);
  const [advertisementsBeaconTimeRange, setAdvertisementsBeaconTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24, "beacon_advertisements");
  const [advertisementsProbeRespTimeRange, setAdvertisementsProbeRespTimeRange] =useUrlTimeRange(Presets.RELATIVE_HOURS_24, "proberesp_advertisements");
  const [activeChannelsTimeRange, setActiveChannelsTimeRange] = useState(Presets.RELATIVE_HOURS_24);
  const [discoFramesTimeRange, setDiscoFramesTimeRange] = useState(Presets.RELATIVE_HOURS_24);
  const [discoPairsTimeRange, setDiscoPairsTimeRange] = useState(Presets.RELATIVE_HOURS_24);
  const [channelSwitchesTimeRange, setChannelSwitchesTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24, "channel_switches");
  const [discoAnomaliesTimeRange, setDiscoAnomaliesTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24, "disco_anomalies");
  const [advertisementAnomaliesTimeRange, setAdvertisementAnomaliesTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24, "advertisement_anomalies");
  const [banditsTimeRange, setBanditsTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24, "bandits");
  const [devicesTimeRange, setDevicesTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24, "devices");

  const [waterfallFrequency, setWaterfallFrequency] = useState(0);
  const signalTap = useCardTap("signal_tap", bssid ? bssid.signal_strength : null);

  const [trilaterationTimeRange, setTrilaterationTimeRange] = useUrlTimeRange(Presets.RELATIVE_MINUTES_15, "trilateration");
  const applyTrilaterationTimeRange = useApplyTimeRange(setTrilaterationTimeRange, "trilateration");
  const [trilaterationResult, setTrilaterationResult] = useState(null);
  const [trilaterationError, setTrilaterationError] = useState(null);
  const [trilaterationRevision, setTrilaterationRevision] = useState(0);

  const [notFound, setNotFound] = useState(false);
  const [tookTooLong, setTookTooLong] = useState(false);

  const [revision, setRevision] = useState(new Date());

  usePageTitle(bssid ? `BSSID: ${bssid.summary.bssid.address}` : "BSSID Details");

  useEffect(() => {
    setBSSID(null);
    dot11Service.findBSSID(bssidParam, selectedTaps, (response) => {
      setNotFound(false);
      setBSSID(response.data)
    }, (error) => {
      const status = error && error.response ? error.response.status : null;

      setNotFound(true);
      setTookTooLong(status === 422);
      if (status !== 404 && status !== 400 && status !== 422) {
        toast.error("Could not fetch BSSID.")
      }
    });
  }, [bssidParam, selectedTaps, revision]);

  useEffect(() => {
    if (bssid) {
      setSSIDs(null);
      dot11Service.findSSIDsOfBSSID(bssidParam, ssidsTimeRange, selectedTaps, (ssids) => setSSIDs(ssids));
    }
  }, [ssidsTimeRange, selectedTaps, bssid, notFound]);

  useEffect(() => {
    if (!bssid) {
      return undefined;
    }

    let current = true;
    setTrilaterationResult(null);
    dot11Service.findBSSIDLocation(bssidParam, null, null, trilaterationTimeRange,
        result => current && setTrilaterationResult(result), message => current && setTrilaterationError(message));

    return () => {
      current = false;
    };
  }, [bssidParam, selectedTaps, trilaterationRevision, trilaterationTimeRange, bssid]);

  useEffect(() => {
    if (bssid) {
      setWaterfallFrequency(preferredFrequency(bssid.frequencies, bssid.channels));
    }
  }, [bssid]);

  useEffect(() => {
    enableTapSelector(tapContext);

    return () => {
      disableTapSelector(tapContext);
    }
  }, [tapContext]);

  const ssidsTable = () => {
    if (!ssids || !bssid) {
      return <LoadingSpinner />
    }

    if (ssids.length === 0) {
      return <div className="alert alert-info mb-0">No advertised SSIDs recorded.</div>
    }

    return (
        <table style={{width: "100%"}}>
          <tbody>
          <BSSIDDetailsRows bssid={bssid.summary.bssid} ssids={ssids} loading={false} hideBSSIDLink={true}/>
          </tbody>
        </table>
    )
  }

  const onTrilaterationRefresh = () => {
    setTrilaterationRevision((prevRev => prevRev + 1));
  }

  if (notFound) {
    return (
      <div className="alert alert-warning">
        {tookTooLong
            ? "Loading the BSSID took too long. Select fewer taps."
            : "BSSID not found. Make sure you have the correct taps selected."}
      </div>
    )
  }

  if (!bssid) {
    return <LoadingSpinner />
  }

  const hasSsids = bssid.summary.advertised_ssid_names.length > 0;

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.OVERVIEW}>WiFi</Link></li>
                <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.INDEX}>BSSIDs</Link></li>
                <li className="breadcrumb-item">{bssid.summary.bssid.address}</li>
                <li className="breadcrumb-item active" aria-current="page">Details</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row">
          <div className="col-md-12">
            <SectionMenuBar items={BSSID_MENU_ITEMS(bssid.summary.bssid.address)}
                            activeRoute={ApiRoutes.DOT11.NETWORKS.BSSIDS.DETAILS(bssid.summary.bssid.address) }/>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <h1>
              BSSID &quot;{bssid.summary.bssid.address} ({bssid.summary.bssid.oui ? bssid.summary.bssid.oui : "Unknown Vendor"})&quot;
            </h1>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="BSSID Information"
                                       helpLink="https://go.nzyme.org/wifi-bssid-details"
                                       fixedAppliedTimeRange={Presets.ALL_TIME} />

                <dl className="mb-0">
                  <dt>MAC Address</dt>
                  <dd>
                    <Dot11MacAddress addressWithContext={bssid.summary.bssid} />
                  </dd>
                  <dt>Vendor</dt>
                  <dd>
                    {bssid.summary.bssid.oui ? bssid.summary.bssid.oui : "Unknown"}
                  </dd>
                  <dt>Recognized As</dt>
                  <dd className="text-break"><RecognizedAs bssid={bssid.summary.bssid.address} timeRange={Presets.ALL_TIME} /></dd>
                  <dt>Name &amp; Description (from Context)</dt>
                  <dd>
                    <MacAddressContextLine address={bssid.summary.bssid.address}
                                           context={bssid.summary.bssid.context}
                                           onChange={() => setRevision(new Date())} />
                  </dd>
                </dl>
              </div>
            </div>
          </div>

          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Activity"
                                       fixedAppliedTimeRange={Presets.ALL_TIME} />

                <dl className="mb-0">
                  <dt>First Seen</dt>
                  <dd>
                    {moment(bssid.summary.first_seen).format()}{' '}
                    <span className="text-muted">(Note: This value is affected by data retention times.)</span>
                  </dd>
                  <dt>Last Seen</dt>
                  <dd>{moment(bssid.summary.last_seen).format()}</dd>
                </dl>
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Advertised SSIDs"
                                       timeRange={ssidsTimeRange}
                                       setTimeRange={setSsidsTimeRange} />

                {ssidsTable()}
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title={hasSsids ? "Likely Related BSSIDs Without SSID" : "Likely Same Device"}
                                       helpLink="https://go.nzyme.org/wifi-hidden-ssids-same-device"
                                       timeRange={siblingsTimeRange}
                                       setTimeRange={setSiblingsTimeRange} />

                <p className="text-muted">
                  {hasSsids
                      ? "BSSIDs with a neighboring address that advertise no SSID are likely hidden networks of the same device."
                      : "Other BSSIDs with a neighboring address are likely sent by the same device."}
                  {" "}An address is chosen by its sender, so this is a hint and no proof.
                </p>

                <BSSIDSiblings bssid={bssid.summary.bssid.address}
                               timeRange={siblingsTimeRange}
                               withoutSsidOnly={hasSsids} />
              </div>
            </div>
          </div>
        </div>

        <BSSIDFingerprints bssid={bssid.summary.bssid.address}
                           timeRange={fingerprintsTimeRange}
                           setTimeRange={setFingerprintsTimeRange} />

        <div className="row mt-3">
          <div className="col-md-8">
            <div className="row">
              <div className="col-md-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Average Signal Strength"
                                           smallText="All Channels"
                                           fixedAppliedTimeRange={Presets.RELATIVE_MINUTES_15} />

                    <TapBasedSignalStrengthTable strengths={bssid.signal_strength}/>
                  </div>
                </div>
              </div>
            </div>

            <div className="row mt-3">
              <div className="col-md-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Signal Waterfall"
                                           timeRange={signalWaterfallTimeRange}
                                           setTimeRange={setSignalWaterfallTimeRange} />

                    {!signalTap.taps ? <LoadingSpinner /> : null}

                    {signalTap.taps && !signalTap.tap ?
                        <div className="alert alert-info mb-0">No taps to show the signal of.</div> : null}

                    {signalTap.tap ?
                        <React.Fragment>
                          <div className="d-flex align-items-center gap-3 mb-2">
                            <CardTapSelector taps={signalTap.taps} tap={signalTap.tap} setTap={signalTap.setTap} />

                            <ChannelSelector currentFrequency={waterfallFrequency}
                                             setFrequency={setWaterfallFrequency}
                                             frequencies={bssid.frequencies}
                                             channels={bssid.channels}/>
                          </div>

                          <BSSIDSignalWaterfallChart bssid={bssid.summary.bssid.address}
                                                     frequency={waterfallFrequency}
                                                     timeRange={signalWaterfallTimeRange}
                                                     tap={signalTap.tap} />
                        </React.Fragment> : null}
                  </div>
                </div>
              </div>
            </div>

            <div className="row mt-3">
              <div className="col-md-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Physical Location / Trilateration"
                                           helpLink="https://go.nzyme.org/wifi-trilateration"
                                           urlKey="trilateration"
                                           timeRange={trilaterationTimeRange}
                                           setTimeRange={setTrilaterationTimeRange} />

                    <TrilaterationBuilding data={trilaterationResult}
                                           source={bssidParam}
                                           error={trilaterationError}
                                           onRetry={onTrilaterationRefresh}
                                           onRefresh={onTrilaterationRefresh}
                                           timeRange={trilaterationTimeRange}
                                           setTimeRange={applyTrilaterationTimeRange} />
                  </div>
                </div>
              </div>
            </div>

            <div className="row mt-3">
              <div className="col-md-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Beacon Advertisements"
                                           urlKey="beacon_advertisements"
                                           timeRange={advertisementsBeaconTimeRange}
                                           setTimeRange={setAdvertisementsBeaconTimeRange} />

                    <BSSIDAdvertisementHistogram bssid={bssid.summary.bssid.address}
                                                 timeRange={advertisementsBeaconTimeRange}
                                                 setTimeRange={setAdvertisementsBeaconTimeRange}
                                                 urlKey="beacon_advertisements"
                                                 parameter="beacon_count" />
                  </div>
                </div>
              </div>
            </div>

            <div className="row mt-3">
              <div className="col-md-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Probe Response Advertisements"
                                           urlKey="proberesp_advertisements"
                                           timeRange={advertisementsProbeRespTimeRange}
                                           setTimeRange={setAdvertisementsProbeRespTimeRange} />

                    <BSSIDAdvertisementHistogram bssid={bssid.summary.bssid.address}
                                                 urlKey="proberesp_advertisements"
                                                 timeRange={advertisementsProbeRespTimeRange}
                                                 setTimeRange={setAdvertisementsProbeRespTimeRange}
                                                 parameter="proberesp_count"/>
                  </div>
                </div>
              </div>
            </div>

            <div className="row mt-3">
              <div className="col-md-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Active Channels"
                                           helpLink="https://go.nzyme.org/wifi-channels"
                                           timeRange={activeChannelsTimeRange}
                                           setTimeRange={setActiveChannelsTimeRange} />

                    <BSSIDChannelUsageHistogram bssid={bssid.summary.bssid.address}
                                                timeRange={activeChannelsTimeRange} />
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div className="col-md-4">
            <div className="row">
              <div className="col-md-12">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Clients connected to BSSID"
                                           helpLink="https://go.nzyme.org/wifi-bssid-clients"
                                           fixedAppliedTimeRange={Presets.RELATIVE_HOURS_24} />

                    <SSIDAccessPointClients clients={bssid.clients}
                                            total={bssid.clients_total}
                                            limit={bssid.clients_limit} />
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Disconnection Frames"
                                       timeRange={discoFramesTimeRange}
                                       setTimeRange={setDiscoFramesTimeRange} />

                <DiscoHistogram timeRange={discoFramesTimeRange}
                                setTimeRange={setDiscoFramesTimeRange}
                                bssids={[bssid.summary.bssid.address]} />

                <p className="text-muted mb-0 mt-3">
                  Disconnection activity refers to the sum of deauthentication and disassociation frames.
                </p>
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Top Disconnection Pairs"
                                       timeRange={discoPairsTimeRange}
                                       setTimeRange={setDiscoPairsTimeRange} />

                <DiscoPairsTable bssids={[bssid.summary.bssid.address]}
                                 timeRange={discoPairsTimeRange}
                                 highlightValue={bssid.summary.bssid.address} />

                <p className="mb-0 mt-3 text-muted">
                  The address of this BSSID is <span className="highlighted">highlighted.</span>
                </p>
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Channel Switch Announcements"
                                       urlKey="channel_switches"
                                       timeRange={channelSwitchesTimeRange}
                                       setTimeRange={setChannelSwitchesTimeRange}
                                       internalLink={filteredLink(ApiRoutes.DOT11.CHANNEL_SWITCHES.INDEX,
                                           macFilter("bssid", bssid.summary.bssid.address))}
                                       helpLink="https://go.nzyme.org/channel-switches" />

                <ChannelSwitchAnnouncements bssids={[bssid.summary.bssid.address]}
                                            timeRange={channelSwitchesTimeRange}
                                            perPage={10} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Disconnection Anomalies"
                                       urlKey="disco_anomalies"
                                       timeRange={discoAnomaliesTimeRange}
                                       setTimeRange={setDiscoAnomaliesTimeRange}
                                       internalLink={discoAnomaliesLink(bssid.summary.bssid.address, null,
                                           discoAnomaliesTimeRange)}
                                       helpLink="https://go.nzyme.org/disco-anomalies" />

                <DiscoAnomalies filters={macFilter("bssid", bssid.summary.bssid.address)}
                                timeRange={discoAnomaliesTimeRange}
                                perPage={10} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Advertisement Anomalies"
                                       urlKey="advertisement_anomalies"
                                       timeRange={advertisementAnomaliesTimeRange}
                                       setTimeRange={setAdvertisementAnomaliesTimeRange}
                                       internalLink={advertisementAnomaliesLink(bssid.summary.bssid.address, null,
                                           advertisementAnomaliesTimeRange)} />

                <AdvertisementAnomalies bssids={[bssid.summary.bssid.address]}
                                        timeRange={advertisementAnomaliesTimeRange}
                                        perPage={10} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Recognized Devices"
                                       urlKey="devices"
                                       timeRange={devicesTimeRange}
                                       setTimeRange={setDevicesTimeRange}
                                       helpLink={DEVICE_DEFINITIONS_HELP_LINKS.RECOGNITION} />

                <RecognizedDevices bssid={bssid.summary.bssid.address} timeRange={devicesTimeRange} />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Detected Bandits"
                                       urlKey="bandits"
                                       timeRange={banditsTimeRange}
                                       setTimeRange={setBanditsTimeRange}
                                       internalLink={banditDetectionsOfBssidLink(bssid.summary.bssid.address,
                                           banditsTimeRange)}
                                       helpLink={BANDITS_HELP_LINKS.DETECTIONS} />

                <BanditDetections filters={macFilter("bssid", bssid.summary.bssid.address)}
                                  timeRange={banditsTimeRange}
                                  perPage={10} />
              </div>
            </div>
          </div>
        </div>

      </React.Fragment>
  )

}

export default BSSIDDetailsPage;