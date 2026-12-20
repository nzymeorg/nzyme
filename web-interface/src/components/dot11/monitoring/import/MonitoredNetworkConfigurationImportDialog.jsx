import React, {useEffect, useState} from "react";
import Dot11Service from "../../../../services/Dot11Service";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import Dot11MacAddress from "../../../shared/context/macs/Dot11MacAddress";

import numeral from "numeral";
import {countryCodeToName, MAX_COUNTRY_CODES_OF_NETWORK} from "../CountryCodes";

const dot11Service = new Dot11Service();

const countryCodes = (importData) => importData.country_codes ? importData.country_codes : [];

function MonitoredNetworkConfigurationImportDialog(props) {

  const uuid = props.uuid;
  const onSubmit = props.onSubmit;

  const [previewImport, setPreviewImport] = useState(false);
  const [importData, setImportData] = useState(null);

  const [selectedBSSIDs, setSelectedBSSIDs] = useState([]);
  const [selectedChannels, setSelectedChannels] = useState([]);
  const [selectedSecSuites, setSelectedSecSuites] = useState([]);
  const [selectedCountryCodes, setSelectedCountryCodes] = useState([]);

  const [network, setNetwork] = useState(null);
  const [submitError, setSubmitError] = useState(null);

  useEffect(() => {
    if (!previewImport) {
      return;
    }

    let active = true;

    dot11Service.getMonitoredNetworkImportData(uuid, (data) => active && setImportData(data));

    // Without the network, the node alone says if the selected country codes fit.
    dot11Service.findMonitoredSSID(uuid, (loaded) => active && setNetwork(loaded), () => {}, () => {});

    return () => {
      active = false;
    }
  }, [uuid, previewImport]);

  useEffect(() => {
    if (importData) {
     importData.bssids.forEach((bssid) => {
       if (!bssid.exists) {
         setSelectedBSSIDs(prev => [...prev, bssid.bssid.address]);
       }
     });

      importData.channels.forEach((channel) => {
        if (!channel.exists) {
          setSelectedChannels(prev => [...prev, channel.channel]);
        }
      });

      importData.security_suites.forEach((ss) => {
        if (!ss.exists) {
          setSelectedSecSuites(prev => [...prev, ss.security_suite]);
        }
      });

      countryCodes(importData).forEach((country) => {
        if (!country.exists) {
          setSelectedCountryCodes(prev => [...prev, country.country_code]);
        }
      });
    }
  }, [importData]);

  const newCountryCodes = () => {
    return countryCodes(importData).filter((c) => !c.exists && selectedCountryCodes.includes(c.country_code)).length;
  }

  const countryCodesLeft = () => {
    return network && network.countries ? MAX_COUNTRY_CODES_OF_NETWORK - network.countries.length : null;
  }

  const tooManyCountryCodes = () => {
    return countryCodesLeft() !== null && newCountryCodes() > countryCodesLeft();
  }

  const formReady = () => {
    return (selectedBSSIDs.length > 0 || selectedChannels.length > 0 || selectedSecSuites.length > 0
        || selectedCountryCodes.length > 0) && !tooManyCountryCodes()
  }

  const submit = () => {
    const bssidsData = [];

    selectedBSSIDs.forEach((b) => {
      importData.bssids.forEach((ib) => {
        if (ib.bssid.address === b) {
          const frameTypes = {};
          ib.fingerprints.forEach((fp) => {
            const types = (fp.in_beacons ? 1 : 0) | (fp.in_probe_responses ? 2 : 0);
            if (types !== 0) {
              frameTypes[fp.fingerprint] = types;
            }
          });

          bssidsData.push({
            bssid: ib.bssid.address,
            fingerprints: ib.fingerprints.map((fp) => fp.fingerprint),
            frame_types: frameTypes
          })
        }
      });
    });

    setSubmitError(null);
    dot11Service.writeMonitoredNetworkImportData(
        uuid, bssidsData, selectedChannels, selectedSecSuites, selectedCountryCodes, onSubmit, (error) => {
          setSubmitError(error.response && error.response.status === 422 && error.response.data
              && error.response.data.message ? error.response.data.message : "The import failed.");
        }
    );
  }

  const currentlyMonitored = (state) => {
    if (state) {
      return <span><i className="fa-regular fa-circle-check text-success"></i> Monitored</span>
    } else {
      return <span><i className="fa-regular fa-circle-xmark text-danger"></i> Not Monitored</span>
    }
  }

  const bssidIsSelected = (bssid) => {
    return selectedBSSIDs.includes(bssid);
  }

  const channelIsSelected = (channel) => {
    return selectedChannels.includes(channel);
  }

  const secSuiteIsSelected = (ss) => {
    return selectedSecSuites.includes(ss);
  }

  const onCountryCodeSelection = (countryCode) => {
    if (selectedCountryCodes.includes(countryCode)) {
      setSelectedCountryCodes(selectedCountryCodes.filter(c => c !== countryCode));
    } else {
      setSelectedCountryCodes(prev => [...prev, countryCode]);
    }
  }

  const onBSSIDSelection = (bssid) => {
    if (selectedBSSIDs.includes(bssid)) {
      setSelectedBSSIDs(selectedBSSIDs.filter(b => b !== bssid));
    } else {
      setSelectedBSSIDs(prev => [...prev, bssid]);
    }
  }

  const onChannelSelection = (channel) => {
    if (selectedChannels.includes(channel)) {
      setSelectedChannels(selectedChannels.filter(c => c !== channel));
    } else {
      setSelectedChannels(prev => [...prev, channel]);
    }
  }

  const onSecSuiteSelection = (ss) => {
    if (selectedSecSuites.includes(ss)) {
      setSelectedSecSuites(selectedSecSuites.filter(s => s !== ss));
    } else {
      setSelectedSecSuites(prev => [...prev, ss]);
    }
  }

  const selectAll = (target) => {
    switch (target) {
      case "bssids":
        setSelectedBSSIDs([]);
        importData.bssids.forEach((ib) => {
          setSelectedBSSIDs(prev => [...prev, ib.bssid.address]);
        })
        break;
      case "channels":
        setSelectedChannels([]);
        importData.channels.forEach((ic) => {
          setSelectedChannels(prev => [...prev, ic.channel])
        })
        break;
      case "secsuites":
        setSelectedSecSuites([]);
        importData.security_suites.forEach((iss) => {
          setSelectedSecSuites(prev => [...prev, iss.security_suite])
        })
        break;
      case "countrycodes":
        setSelectedCountryCodes(countryCodes(importData).map((country) => country.country_code));
        break;
    }
  }

  const unselectAll = (target) => {
    switch (target) {
      case "bssids":
        setSelectedBSSIDs([]);
        break;
      case "channels":
        setSelectedChannels([]);
        break;
      case "secsuites":
        setSelectedSecSuites([]);
        break;
      case "countrycodes":
        setSelectedCountryCodes([]);
        break;
    }
  }

  const noDataWarning = (data) => {
    if (!data || data.length === 0) {
      return <div className="alert alert-info">
        No data was located for the monitored network. Ensure that access points broadcasting this network are present
        and within the range of the Nzyme taps accessible to your user.
      </div>
    }
  }

  if (!previewImport) {
    return (
        <button type="button" className="btn btn-primary btn-sm" onClick={() => setPreviewImport(true)}>
          Preview Import
        </button>
    )
  }

  if (previewImport && !importData) {
    return <LoadingSpinner />
  }

  const withoutParameters = (bssid) => bssid.fingerprints.filter((fp) => !fp.parameters_known).length;

  return (
      <React.Fragment>
        <h4>BSSIDs</h4>

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th style={{width: 55}}>Import</th>
            <th style={{width: 145}}>Currently Monitored</th>
            <th>BSSID</th>
            <th>OUI</th>
            <th>Fingerprints</th>
          </tr>
          </thead>
          <tbody>
          {importData.bssids.map((bssid, i) => {
            return (
                <tr key={i}>
                  <td style={{textAlign: "center"}}>
                    <input className="form-check-input"
                           type="checkbox"
                           checked={bssidIsSelected(bssid.bssid.address)}
                           onChange={() => onBSSIDSelection(bssid.bssid.address)}/>
                  </td>
                  <td>{currentlyMonitored(bssid.exists)}</td>
                  <td><Dot11MacAddress addressWithContext={bssid.bssid}/></td>
                  <td>{bssid.bssid.oui ? bssid.bssid.oui : "Unknown"}</td>
                  <td>
                    {bssid.fingerprints.length}
                    {withoutParameters(bssid) > 0 ?
                        <span className="text-muted"> ({withoutParameters(bssid)} without known parameters)</span>
                        : null}
                    {bssid.fingerprints_limited ?
                        <span className="text-muted"> (limited to the {bssid.fingerprints_limit} most reported)</span>
                        : null}
                    {bssid.fingerprints_unavailable ?
                        <span className="text-muted"> (too many to read)</span> : null}
                  </td>
                </tr>
            )
          })}
          </tbody>
        </table>

        {noDataWarning(importData.bssids)}

        <button type="button" className="btn btn-sm btn-outline-secondary" onClick={() => selectAll("bssids")}>
          Select All BSSIDs
        </button>{' '}
        <button type="button" className="btn btn-sm btn-outline-secondary" onClick={() => unselectAll("bssids")}>
          Unselect All BSSIDs
        </button>

        <h4 className="mt-4">Channels</h4>

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th style={{width: 55}}>Import</th>
            <th style={{width: 145}}>Currently Monitored</th>
            <th>Frequency</th>
          </tr>
          </thead>
          <tbody>
          {importData.channels.map((channel, i) => {
            return (
                <tr key={i}>
                  <td style={{textAlign: "center"}}>
                    <input className="form-check-input"
                           type="checkbox"
                           checked={channelIsSelected(channel.channel)}
                           onChange={() => onChannelSelection(channel.channel)}/>
                  </td>
                  <td>{currentlyMonitored(channel.exists)}</td>
                  <td>{numeral(channel.channel).format("0,0")} MHz</td>
                </tr>
            )
          })}
          </tbody>
        </table>

        {noDataWarning(importData.channels)}

        <button type="button" className="btn btn-sm btn-outline-secondary" onClick={() => selectAll("channels")}>
          Select All Channels
        </button>{' '}
        <button type="button" className="btn btn-sm btn-outline-secondary" onClick={() => unselectAll("channels")}>
          Unselect All Channels
        </button>

        <h4 className="mt-4">Security Suites</h4>

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th style={{width: 55}}>Import</th>
            <th style={{width: 145}}>Currently Monitored</th>
            <th>Security Suite</th>
          </tr>
          </thead>
          <tbody>
          {importData.security_suites.map((ss, i) => {
            return (
                <tr key={i}>
                  <td style={{textAlign: "center"}}>
                    <input className="form-check-input"
                           type="checkbox"
                           checked={secSuiteIsSelected(ss.security_suite)}
                           onChange={() => onSecSuiteSelection(ss.security_suite)}/>
                  </td>
                  <td>{currentlyMonitored(ss.exists)}</td>
                  <td>{ss.security_suite}</td>
                </tr>
            )
          })}
          </tbody>
        </table>

        {noDataWarning(importData.security_suites)}

        <button type="button" className="btn btn-sm btn-outline-secondary" onClick={() => selectAll("secsuites")}>
          Select All Security Suites
        </button>{' '}
        <button type="button" className="btn btn-sm btn-outline-secondary" onClick={() => unselectAll("secsuites")}>
          Unselect All Security Suites
        </button>

        <h4 className="mt-4">Country Codes</h4>

        <table className="table table-sm table-hover table-striped">
          <thead>
          <tr>
            <th style={{width: 55}}>Import</th>
            <th style={{width: 145}}>Currently Monitored</th>
            <th>Country Code</th>
          </tr>
          </thead>
          <tbody>
          {countryCodes(importData).map((country) => {
            return (
                <tr key={country.country_code}>
                  <td style={{textAlign: "center"}}>
                    <input className="form-check-input"
                           type="checkbox"
                           checked={selectedCountryCodes.includes(country.country_code)}
                           onChange={() => onCountryCodeSelection(country.country_code)}/>
                  </td>
                  <td>{currentlyMonitored(country.exists)}</td>
                  <td>{countryCodeToName(country.country_code)}</td>
                </tr>
            )
          })}
          </tbody>
        </table>

        {noDataWarning(countryCodes(importData))}

        {tooManyCountryCodes() ?
            <div className="alert alert-warning">
              A network has at most {MAX_COUNTRY_CODES_OF_NETWORK} expected country codes.{" "}
              {countryCodesLeft() > 0 ?
                  "This network can take " + countryCodesLeft() + " more."
                  : "This network can take no more."}
            </div> : null}

        <button type="button" className="btn btn-sm btn-outline-secondary" onClick={() => selectAll("countrycodes")}>
          Select All Country Codes
        </button>{' '}
        <button type="button" className="btn btn-sm btn-outline-secondary" onClick={() => unselectAll("countrycodes")}>
          Unselect All Country Codes
        </button>

        {submitError ? <div className="alert alert-danger mt-4 mb-0">{submitError}</div> : null}

        <div className="mt-4">
          <button type="button" className="btn btn-primary" onClick={submit} disabled={!formReady()}>
            Perform Data Import
          </button>
        </div>
      </React.Fragment>
  )

}

export default MonitoredNetworkConfigurationImportDialog;