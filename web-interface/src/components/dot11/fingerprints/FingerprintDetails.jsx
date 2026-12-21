import React, {useContext, useEffect, useState} from "react";
import Dot11Service from "../../../services/Dot11Service";
import {TapContext} from "../../../App";
import LoadingSpinner from "../../misc/LoadingSpinner";
import {parameterTitles} from "./FingerprintResolutions";
import {capabilityBit, isUnset} from "./FingerprintFields";
import AccessPointFingerprint from "./AccessPointFingerprint";

const dot11Service = new Dot11Service();

const CAPABILITY_INFORMATION = [
  "infrastructure_type", "privacy", "short_preamble", "pbcc", "channel_agility", "short_slot_time", "dsss_ofdm"
];
const BYTE_FIELDS = [
  "Supported MCS Set", "HT Extended Capabilities", "Transmit Beamforming Capabilities",
  "Antenna Selection Capabilities", "RSN: Capabilities", "RSN: Further Fields", "WPA: Further Fields", "Not Decoded"
];

const UNNAMED_BITS = "Bits Without Name";

const none = <span className="text-muted">None</span>;

const text = (value) => isUnset(value) ? <span className="text-muted">{value}</span> : value;

function Block({title, children}) {
  return (
      <div className="fingerprint-block">
        <h5>{title}</h5>
        {children}
      </div>
  )
}

function Rows({children}) {
  return (
      <table className="table table-sm fingerprint-parameters mb-0">
        <tbody>{children}</tbody>
      </table>
  )
}

function Row({name, children}) {
  return (
      <tr>
        <td>{name}</td>
        <td className="text-break">{children}</td>
      </tr>
  )
}

function Bytes({parameter}) {
  const length = parameter.value.length / 2;

  return (
      <p className="fingerprint-bytes text-muted text-break mb-0">
        {length} {length === 1 ? "byte" : "bytes"}: <span className="machine-data">{parameter.value}</span>
      </p>
  )
}

function Fields({parameter}) {
  return parameter.fields.filter((field) => field.name !== "Length").map((field) => (
      <Row key={field.name} name={field.name}>
        {BYTE_FIELDS.includes(field.name) ? <span className="machine-data">{field.value}</span> : text(field.value)}
      </Row>
  ))
}

function Rates({supported, extended}) {
  const fields = supported.fields.concat(extended.fields);
  const basic = fields.filter((field) => field.value === "Basic").map((field) => field.name.replace(" Mbps", ""));
  const selectors = fields.filter((field) => field.value === "Required");

  return (
      <Rows>
        <Row name={supported.title}>{supported.summary && supported.summary !== "None" ? supported.summary : none}</Row>
        <Row name={extended.title}>{extended.summary && extended.summary !== "None" ? extended.summary : none}</Row>
        <Row name="Basic Rates">{basic.length === 0 ? none : basic.join(", ") + " Mbps"}</Row>
        {selectors.map((selector, i) => <Row key={i} name={selector.name}>{selector.value}</Row>)}
      </Rows>
  )
}

function Element({parameter, children}) {
  if (parameter.value === "") {
    return <p className="text-muted mb-0">The frames had no {parameter.title} element.</p>
  }

  return (
      <React.Fragment>
        {children}
        <Bytes parameter={parameter} />
      </React.Fragment>
  )
}

function ExtendedCapabilities({parameter}) {
  const set = parameter.fields.filter((field) => capabilityBit(field.name) && !isUnset(field.value));
  const unnamed = parameter.fields.find((field) => field.name === UNNAMED_BITS);

  if (set.length === 0 && !unnamed) {
    return <p className="mb-2">No capability is set.</p>
  }

  return (
      <Rows>
        {set.map((field) => {
          const capability = capabilityBit(field.name);

          return (
              <Row key={field.name} name={capability.name}>
                <span className="text-muted">{capability.bit}</span>
              </Row>
          )
        })}
        {unnamed ?
            <Row name={<span className="text-muted">Not named</span>}>
              <span className="text-muted">Bits {unnamed.value}</span>
            </Row> : null}
      </Rows>
  )
}

export default function FingerprintDetails({fingerprint, taps, timeRange, onShareable}) {

  const tapContext = useContext(TapContext);
  const selectedTaps = taps ? taps : tapContext.taps;
  const tapsKey = Array.isArray(selectedTaps) ? selectedTaps.join(",") : selectedTaps;

  const [details, setDetails] = useState(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const controller = new AbortController();

    setDetails(null);
    setFailed(false);
    dot11Service.findFingerprint(fingerprint, selectedTaps, (response) => {
      setDetails(response);
      if (onShareable) {
        onShareable(response.shareable);
      }
    }, () => setFailed(true), controller.signal);

    return () => controller.abort();
  }, [fingerprint, tapsKey]);

  if (failed) {
    return <div className="alert alert-warning mb-0">Could not load the parameters of the fingerprint.</div>
  }

  if (!details) {
    return <LoadingSpinner />
  }

  if (!details.parameters_known) {
    return (
        <div className="alert alert-info mb-0">
          The parameters of this fingerprint are not known.
        </div>
    )
  }

  const parameter = (id) => details.parameters.find((p) => p.parameter === id);
  const security = parameter("security");
  const ht = parameter("ht_capabilities");
  const extended = parameter("extended_capabilities");
  const vht = parameter("vht_capabilities");
  const he = parameter("he_capabilities");

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-xl-4 col-md-6">
            <Block title="Capability Information">
              <Rows>
                {CAPABILITY_INFORMATION.map(parameter).map((p) => <Row key={p.parameter} name={p.title}>{text(p.summary)}</Row>)}
              </Rows>
            </Block>

            <Block title="Rates">
              <Rates supported={parameter("supported_rates")} extended={parameter("extended_supported_rates")} />
            </Block>

            <Block title="Security">
              <Rows>
                <Row name={parameter("wps").title}>{text(parameter("wps").summary)}</Row>
                {security.value === "" ? <Row name="Encryption">{none}</Row> : <Fields parameter={security} />}
              </Rows>
              {security.value === "" ? null : <Bytes parameter={security} />}
            </Block>
          </div>

          <div className="col-xl-4 col-md-6">
            <Block title={ht.title}>
              <Element parameter={ht}>
                <Rows><Fields parameter={ht} /></Rows>
              </Element>
            </Block>
          </div>

          <div className="col-xl-4 col-md-12">
            <Block title={extended.title}>
              <Element parameter={extended}>
                <ExtendedCapabilities parameter={extended} />
              </Element>
            </Block>

            <Block title={vht.title}>
              <Element parameter={vht} />
            </Block>

            <Block title={he.title}>
              <Element parameter={he} />
            </Block>
          </div>
        </div>

        <Block title="Fingerprint at Each Resolution">
          <table className="table table-sm mb-0">
            <thead>
            <tr>
              <th>Resolution</th>
              <th>Fingerprint</th>
              <th>Parameters Left Out</th>
              <th>Fields Left Out</th>
            </tr>
            </thead>
            <tbody>
            {details.resolutions.map((resolution) => (
                <tr key={resolution.resolution}>
                  <td>{resolution.title}</td>
                  <td>
                    <AccessPointFingerprint fingerprint={resolution.fingerprint}
                                            resolution={resolution.resolution}
                                            timeRange={timeRange} />
                  </td>
                  <td>{resolution.excluded_parameters.length === 0 ? none : parameterTitles(resolution.excluded_parameters)}</td>
                  <td>
                    {resolution.excluded_fields.length === 0 ? none : resolution.excluded_fields.map((excluded) => (
                        <div key={excluded.parameter}>{excluded.title}: {excluded.fields.join(", ")}</div>
                    ))}
                  </td>
                </tr>
            ))}
            </tbody>
          </table>
        </Block>
      </React.Fragment>
  )

}
