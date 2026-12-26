import React, {useState} from "react";
import {isValidMACAddress} from "../../../../util/Tools";
import BanditPicker from "./BanditPicker";

const EMPTY = {
  name: "",
  description: "",
  enabled: true,
  bandit: null,
  bssid: "",
  ssid: "",
  fingerprint: "",
  device_id: ""
};

const criteriaOf = (values) => {
  return {
    bandit_source: values.bandit ? values.bandit.source : null,
    bandit_id: values.bandit ? values.bandit.id : null,
    bssid: values.bssid.trim() === "" ? null : values.bssid.trim(),
    ssid: values.ssid.trim() === "" ? null : values.ssid.trim(),
    fingerprint: values.fingerprint.trim() === "" ? null : values.fingerprint.trim(),
    device_id: values.device_id.trim() === "" ? null : values.device_id.trim()
  }
}

const hasCriteria = (values) => {
  const criteria = criteriaOf(values);
  return Boolean(criteria.bandit_id || criteria.bssid || criteria.ssid || criteria.fingerprint
      || criteria.device_id);
}

const bssidIsValid = (values) => values.bssid.trim() === "" || isValidMACAddress(values.bssid);

const fingerprintIsValid = (values) => {
  return values.fingerprint.trim() === "" || /^[0-9a-fA-F]{64}$/.test(values.fingerprint.trim());
}

export default function BanditExclusionForm({organizationId, tenantId, initialValues = undefined, submitText,
                                              onSubmit}) {

  const [values, setValues] = useState({...EMPTY, ...(initialValues ? initialValues : {})});

  const [isSubmitting, setIsSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState(null);

  const update = (field) => (e) => {
    const value = e.target.type === "checkbox" ? e.target.checked : e.target.value;
    setValues({...values, [field]: value});
  }

  const criteriaAreValid = bssidIsValid(values) && fingerprintIsValid(values);
  const formIsReady = values.name.trim().length > 0 && hasCriteria(values) && criteriaAreValid && !isSubmitting;

  const submit = (e) => {
    e.preventDefault();

    if (!formIsReady) {
      return;
    }

    setIsSubmitting(true);
    setSubmitError(null);

    const payload = {
      name: values.name.trim(),
      description: values.description,
      enabled: values.enabled,
      ...criteriaOf(values)
    };

    onSubmit(payload, (error) => {
      setIsSubmitting(false);
      if (error && error.response && error.response.status === 422 && error.response.data) {
        setSubmitError(error.response.data.message);
      } else {
        setSubmitError("Could not save the exclusion.");
      }
    });
  }

  const effect = () => {
    if (!hasCriteria(values)) {
      return <div className="alert alert-secondary mb-0">Select a bandit or fill in a BSSID, SSID, fingerprint or device ID.</div>
    }

    if (!criteriaAreValid) {
      return <div className="alert alert-secondary mb-0">Correct the marked fields.</div>
    }

    const criteria = criteriaOf(values);
    const conditions = [];
    if (criteria.bssid) {
      conditions.push(<span key="bssid">has the address <bdi>{criteria.bssid}</bdi></span>);
    }
    if (criteria.ssid) {
      conditions.push(<span key="ssid">advertises the SSID &quot;<bdi>{criteria.ssid}</bdi>&quot;</span>);
    }
    if (criteria.fingerprint) {
      conditions.push(<span key="fingerprint">has the fingerprint <bdi>{criteria.fingerprint}</bdi></span>);
    }

    return (
        <div className="alert alert-info text-break mb-0">
          {values.bandit ? <span>The bandit &quot;<bdi>{values.bandit.name}</bdi>&quot; is</span> : "Bandits are"}{" "}
          no longer detected
          {criteria.device_id ?
              <span>{" "}as the device that names itself <bdi>{criteria.device_id}</bdi></span> : null}
          {conditions.length > 0 ?
              <span>
                {" "}at a BSSID that{" "}
                {conditions.map((condition, i) => <span key={i}>{i === 0 ? null : " and "}{condition}</span>)}
              </span> : (criteria.device_id ? null : " at all")}
          . Detections that are recorded already stay.
        </div>
    )
  }

  return (
      <form onSubmit={submit}>
        <div className="mb-3">
          <label htmlFor="exclusion-name" className="form-label">Name</label>
          <input type="text" className="form-control" id="exclusion-name" maxLength={128}
                 value={values.name} onChange={update("name")} />
        </div>

        <div className="mb-3">
          <label htmlFor="exclusion-description" className="form-label">Description <small>Optional</small></label>
          <textarea className="form-control" id="exclusion-description" rows={2}
                    value={values.description} onChange={update("description")} />
          <div className="form-text">
            Describe why this is expected, for example a legitimate BSSID that shares the fingerprint of a bandit.
          </div>
        </div>

        <div className="form-check mb-4">
          <input className="form-check-input" type="checkbox" id="exclusion-enabled"
                 checked={values.enabled} onChange={update("enabled")} />
          <label className="form-check-label" htmlFor="exclusion-enabled">Enabled</label>
        </div>

        <h5>Exclusion Criteria</h5>

        <p className="text-muted">
          The exclusion applies to a detection that matches everything filled in here. Fields that are left empty
          match everything.
        </p>

        <div className="mb-3">
          <label className="form-label">Bandit <small>Optional</small></label>
          <BanditPicker organizationId={organizationId}
                        tenantId={tenantId}
                        selected={values.bandit}
                        onSelect={(bandit) => setValues({...values, bandit: bandit})} />
          <div className="form-text">
            Without a bandit, the exclusion applies to every bandit. With only a bandit, that bandit is switched
            off.
          </div>
        </div>

        <div className="mb-3">
          <label htmlFor="exclusion-bssid" className="form-label">BSSID <small>Optional</small></label>
          <input type="text" className={"form-control" + (bssidIsValid(values) ? "" : " is-invalid")}
                 id="exclusion-bssid" placeholder="AA:BB:CC:DD:EE:FF"
                 value={values.bssid} onChange={update("bssid")} />
          <div className="invalid-feedback">A BSSID is written like AA:BB:CC:DD:EE:FF.</div>
        </div>

        <div className="mb-3">
          <label htmlFor="exclusion-ssid" className="form-label">SSID <small>Optional</small></label>
          <input type="text" className="form-control" id="exclusion-ssid" maxLength={256}
                 value={values.ssid} onChange={update("ssid")} />
          <div className="form-text">
            The BSSID has to advertise exactly this SSID, with the same upper and lower case.
          </div>
        </div>

        <div className="mb-3">
          <label htmlFor="exclusion-fingerprint" className="form-label">Fingerprint <small>Optional</small></label>
          <input type="text" className={"form-control" + (fingerprintIsValid(values) ? "" : " is-invalid")}
                 id="exclusion-fingerprint"
                 value={values.fingerprint} onChange={update("fingerprint")} />
          <div className="invalid-feedback">A fingerprint has 64 characters, the digits 0 to 9 and the letters a to f.</div>
          <div className="form-text">
            A fingerprint of high, medium or low resolution. Someone who sends with an excluded BSSID, SSID or
            fingerprint is not detected either.
          </div>
        </div>

        <div className="mb-3">
          <label htmlFor="exclusion-device-id" className="form-label">Device ID <small>Optional</small></label>
          <input type="text" className="form-control" id="exclusion-device-id" maxLength={128}
                 value={values.device_id} onChange={update("device_id")} />
          <div className="form-text">
            The ID that a bandit names itself with, like the identity of a Pwnagotchi. It is shown on the page of
            a detected bandit. Upper and lower case do not matter.
          </div>
        </div>

        <h5 className="mt-2">Effect</h5>

        <div className="mb-3">{effect()}</div>

        {submitError ? <div className="alert alert-danger">{submitError}</div> : null}

        <button className="btn btn-primary" type="submit" disabled={!formIsReady}>
          {isSubmitting ? <span><i className="fa-solid fa-circle-notch fa-spin"></i> Saving ...</span> : submitText}
        </button>
      </form>
  )

}
