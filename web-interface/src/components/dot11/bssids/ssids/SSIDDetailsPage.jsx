import React, {useContext, useEffect, useState} from "react";
import {Link, useParams} from "react-router-dom";
import ApiRoutes from "../../../../util/ApiRoutes";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import Dot11Service from "../../../../services/Dot11Service";
import {TapContext} from "../../../../App";
import SignalStrength from "../../../shared/SignalStrength";
import InfrastructureTypes from "../../util/InfrastructureTypes";
import WPSInformation from "../../util/WPSInformation";
import SecuritySuites from "../../util/SecuritySuites";
import SSIDCountryCodes from "./SSIDCountryCodes";
import SSIDAdvertisementHistogram from "./SSIDAdvertisementHistogram";
import SSIDSignalWaterfallChart from "./SSIDSignalWaterfallChart";
import SSIDChannelUsageHistogram from "./SSIDChannelUsageHistogram";
import SSIDAccessPointClients from "./SSIDAccessPointClients";
import numeral from "numeral";
import {dot11FrequencyToChannel} from "../../../../util/Tools";
import ChannelSelector, {preferredFrequency} from "../../util/ChannelSelector";
import SSIDMonitoredInformation from "./SSIDMonitoredInformation";
import BSSIDFingerprints from "../../fingerprints/BSSIDFingerprints";
import DiscoHistogram from "../../disco/DiscoHistogram";
import {disableTapSelector, enableTapSelector} from "../../../misc/TapSelector";
import Dot11MacAddress from "../../../shared/context/macs/Dot11MacAddress";
import TapBasedSignalStrengthTable from "../../../shared/TapBasedSignalStrengthTable";
import Dot11SecurityProtocolList from "../../shared/Dot11SecurityProtocolList";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import {Presets} from "../../../shared/timerange/TimeRange";
import usePageTitle from "../../../../util/UsePageTitle";
import SectionMenuBar from "../../../shared/SectionMenuBar";
import {BSSID_MENU_ITEMS} from "../BSSIDMenuItems";
import {SSID_MENU_ITEMS} from "./SSIDMenuItems";
import {useUrlTimeRange} from "../../../shared/timerange/TimeRangeUrl";
import {toast} from "react-toastify";
import useCardTap from "../../../shared/taps/useCardTap";
import CardTapSelector from "../../../shared/taps/CardTapSelector";
import RecognizedDevices from "../devices/RecognizedDevices";
import RecognizedAs from "../devices/RecognizedAs";
import {DEVICE_DEFINITIONS_HELP_LINKS} from "../devices/DeviceDefinitionLinks";

const dot11Service = new Dot11Service();

function SSIDDetailsPage() {

  const {bssidParam} = useParams();
  const {ssidParam} = useParams();
  const {frequencyParam} = useParams();

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [selectedFrequency, setSelectedFrequency] = useState(parseInt(frequencyParam, 10));
  const ssidTimeRange = Presets.ALL_TIME;

  const [ssid, setSSID] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [tookTooLong, setTookTooLong] = useState(false);

  const [advertisementHistogramType, setHistogramAdvertisementType] = useState("beacon_count");
  const [advertisementHistogramTimeRange, setAdvertisementHistogramTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24, "ssid_advertisements");
  const [fingerprintsTimeRange, setFingerprintsTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24, "fingerprints");
  const [channelUsageHistogramTimeRange, setChannelUsageHistogramTimeRange] = useState(Presets.RELATIVE_MINUTES_15);
  const [signalWaterfallTimeRange, setSignalWaterfallTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24, "signal_waterfall");
  const [signalTrackNetwork, setSignalTrackNetwork] = useState(null);
  const signalTap = useCardTap("signal_tap", ssid ? ssid.signal_strength : null);

  const [discoActivityTimeRange, setDiscoActivityTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24, "disco_activity");
  const [devicesTimeRange, setDevicesTimeRange] = useUrlTimeRange(Presets.RELATIVE_HOURS_24, "devices");

  usePageTitle(ssid ? `SSID: ${ssid.ssid}` : "SSID Details");

  useEffect(() => {
    setSSID(null);
    setNotFound(false);
    dot11Service.findSSIDOfBSSID(bssidParam, ssidParam, ssidTimeRange, selectedTaps,
        (response) => setSSID(response.data), (error) => {
          const status = error && error.response ? error.response.status : null;

          setNotFound(true);
          setTookTooLong(status === 422);
          if (status !== 404 && status !== 422) {
            toast.error("Could not fetch SSID.");
          }
        });
  }, [bssidParam, ssidParam, selectedTaps])

  useEffect(() => {
    setSignalTrackNetwork(null);
  }, [bssidParam, ssidParam]);

  // The route parameter changes without a remount when navigating between SSIDs.
  useEffect(() => {
    setSelectedFrequency(parseInt(frequencyParam, 10));
  }, [frequencyParam]);

  useEffect(() => {
    if (ssid && !ssid.frequencies.includes(parseInt(frequencyParam, 10))) {
      setSelectedFrequency(preferredFrequency(ssid.frequencies, ssid.channels));
    }
  }, [ssid, frequencyParam]);

  useEffect(() => {
    enableTapSelector(tapContext);

    return () => {
      disableTapSelector(tapContext);
    }
  }, [tapContext]);

  const signalWaterfallTitle = () => {
    return (
        <span>
          Signal Waterfall for Channel {dot11FrequencyToChannel(selectedFrequency)}{' '}
          ({numeral(selectedFrequency).format("0,0")} MHz)
        </span>
    );
  }

  if (notFound) {
    return (
        <div className="alert alert-warning">
          {tookTooLong
              ? "Loading the SSID took too long. Select fewer taps."
              : "SSID not found. Make sure you have the correct taps selected."}
        </div>
    )
  }

  if (!ssid) {
    return <LoadingSpinner />
  }

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-12">
          <nav aria-label="breadcrumb">
            <ol className="breadcrumb">
              <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.OVERVIEW}>WiFi</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.INDEX}>BSSIDs</Link></li>
              <li className="breadcrumb-item">{ssid.bssid.address}</li>
              <li className="breadcrumb-item">SSIDs</li>
              <li className="breadcrumb-item active" aria-current="page">{ssid.ssid}</li>
            </ol>
          </nav>
        </div>
      </div>

      <div className="row">
        <div className="col-md-12">
          <SectionMenuBar items={SSID_MENU_ITEMS(ssid.bssid.address, ssid.ssid, frequencyParam)}
                          activeRoute={ApiRoutes.DOT11.NETWORKS.SSIDS.DETAILS(ssid.bssid.address, ssid.ssid, frequencyParam)}/>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-md-12">
          <h1>
            Network Details
          </h1>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-md-6">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="SSID Information"
                                     helpLink="https://go.nzyme.org/wifi-ssid-details"
                                     fixedAppliedTimeRange={ssidTimeRange} />

              <dl className="mb-0">
                <dt>BSSID</dt>
                <dd>
                  <Dot11MacAddress addressWithContext={ssid.bssid}
                                   href={ApiRoutes.DOT11.NETWORKS.BSSIDS.DETAILS(ssid.bssid.address)}
                                   withAssetName
                                   showOui={true} />
                </dd>
                <dt>BSSID Recognized As</dt>
                <dd className="text-break"><RecognizedAs bssid={ssid.bssid.address} timeRange={ssidTimeRange} /></dd>
                <dt>Name</dt>
                <dd>{ssid.ssid}</dd>
                <dt>Signal Strength</dt>
                <dd>
                  <SignalStrength strength={ssid.signal_strength_average}
                                  selectedTapCount={selectedTaps === "*" ? null : selectedTaps.length} />
                </dd>
                <dt>Type</dt>
                <dd><InfrastructureTypes types={ssid.infrastructure_types} /></dd>
                <dt>Rates</dt>
                <dd>{ssid.rates ? ssid.rates.filter(n => n).join(", ") + " Mbps" : "N/A"}</dd>
                <dt>Country Code</dt>
                <dd><SSIDCountryCodes countryCodes={ssid.country_codes} /></dd>
              </dl>
            </div>
          </div>
        </div>

        <div className="col-md-6">
          <div className="row">
            <div className="col-md-12">
              <div className="card">
                <div className="card-body">
                  <CardTitleWithControls title="Security & Encryption"
                                         fixedAppliedTimeRange={ssidTimeRange} />

                  <dl className="mb-0">
                    <dt>Protocol</dt>
                    <dd><Dot11SecurityProtocolList protocols={ssid.security_protocols} /></dd>
                    <dt>WPS</dt>
                    <dd><WPSInformation wps={ssid.is_wps} /></dd>
                    <dt>Suite</dt>
                    <dd><SecuritySuites suites={ssid.security_suites} /></dd>
                  </dl>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>

      <SSIDMonitoredInformation ssid={ssid} />

      <BSSIDFingerprints bssid={ssid.bssid.address}
                         ssid={ssid.ssid}
                         timeRange={fingerprintsTimeRange}
                         setTimeRange={setFingerprintsTimeRange} />

      <div className="row mt-3">
        <div className="col-md-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="SSID Advertisements"
                                     urlKey="ssid_advertisements"
                                     timeRange={advertisementHistogramTimeRange}
                                     setTimeRange={setAdvertisementHistogramTimeRange} />

              <select className="form-select form-select-sm" style={{width: 250}}
                      onChange={(e) => { setHistogramAdvertisementType(e.target.value) }}
                      value={advertisementHistogramType}>
                <option value="beacon_count">Beacon Count</option>
                <option value="proberesp_count">Probe Response Count</option>
              </select>

              <SSIDAdvertisementHistogram bssid={ssid.bssid.address}
                                          ssid={ssid.ssid}
                                          urlKey="ssid_advertisements"
                                          timeRange={advertisementHistogramTimeRange}
                                          setTimeRange={setAdvertisementHistogramTimeRange}
                                          parameter={advertisementHistogramType} />
            </div>
          </div>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-md-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Disconnection Activity"
                                     smallText="All SSIDs"
                                     urlKey="disco_activity"
                                     timeRange={discoActivityTimeRange}
                                     setTimeRange={setDiscoActivityTimeRange} />
              <p className="text-muted">
                All deauthentication and disassociation frames indicating a disconnection from this BSSID. This
                includes disconnections initiated by the BSSID as well as by clients.
              </p>

              <DiscoHistogram timeRange={discoActivityTimeRange}
                              urlKey="disco_activity"
                              setTimeRange={setDiscoActivityTimeRange}
                              bssids={[ssid.bssid.address]} />
            </div>
          </div>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-md-12">
          <div className="row">
            <div className="col-md-8">
              <div className="row">
                <div className="col-md-12">
                  <div className="card">
                    <div className="card-body">
                      <CardTitleWithControls title="Average Signal Strength"
                                             smallText="All SSIDs, All Channels"
                                             fixedAppliedTimeRange={Presets.RELATIVE_MINUTES_15} />

                      <TapBasedSignalStrengthTable strengths={ssid.signal_strength}/>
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
                                             timeRange={channelUsageHistogramTimeRange}
                                             setTimeRange={setChannelUsageHistogramTimeRange} />

                      <SSIDChannelUsageHistogram bssid={ssid.bssid.address}
                                                 ssid={ssid.ssid}
                                                 timeRange={channelUsageHistogramTimeRange}/>
                    </div>
                  </div>
                </div>
              </div>
              <div className="row mt-3">
                <div className="col-md-12">
                  <div className="card">
                    <div className="card-body">
                      <CardTitleWithControls title={signalWaterfallTitle()}
                                             timeRange={signalWaterfallTimeRange}
                                             setTimeRange={setSignalWaterfallTimeRange}
                                             settings={signalTrackNetwork ? [{
                                               label: "Configure Signal Track Monitor",
                                               to: ApiRoutes.DOT11.MONITORING.SIGNAL_TRACK_CONFIGURATION(signalTrackNetwork)
                                             }] : null} />

                      {!signalTap.taps ? <LoadingSpinner /> : null}

                      {signalTap.taps && !signalTap.tap ?
                          <div className="alert alert-info mb-0">No taps to show the signal of.</div> : null}

                      {signalTap.tap ?
                          <React.Fragment>
                            <div className="d-flex align-items-center gap-3 mb-2">
                              <CardTapSelector taps={signalTap.taps} tap={signalTap.tap} setTap={signalTap.setTap} />

                              <ChannelSelector currentFrequency={selectedFrequency}
                                               setFrequency={setSelectedFrequency}
                                               frequencies={ssid.frequencies}
                                               channels={ssid.channels}/>
                            </div>

                            <SSIDSignalWaterfallChart bssid={ssid.bssid.address}
                                                      ssid={ssid.ssid}
                                                      frequency={selectedFrequency}
                                                      timeRange={signalWaterfallTimeRange}
                                                      tap={signalTap.tap}
                                                      setConfiguredNetwork={setSignalTrackNetwork} />
                          </React.Fragment> : null}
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
                                             smallText="All SSIDs"
                                             helpLink="https://go.nzyme.org/wifi-bssid-clients"
                                             fixedAppliedTimeRange={ssidTimeRange} />

                      <SSIDAccessPointClients clients={ssid.access_point_clients}
                                              total={ssid.access_point_clients_total}
                                              limit={ssid.access_point_clients_limit} />
                    </div>
                  </div>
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
              <CardTitleWithControls title="Recognized Devices of BSSID"
                                     urlKey="devices"
                                     timeRange={devicesTimeRange}
                                     setTimeRange={setDevicesTimeRange}
                                     helpLink={DEVICE_DEFINITIONS_HELP_LINKS.RECOGNITION} />

              <RecognizedDevices bssid={ssid.bssid.address} timeRange={devicesTimeRange} />
            </div>
          </div>
        </div>
      </div>
    </React.Fragment>
  )

}

export default SSIDDetailsPage;