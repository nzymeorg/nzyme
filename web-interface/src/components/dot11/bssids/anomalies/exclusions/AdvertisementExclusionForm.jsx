import React, {useEffect, useState} from "react";
import {Link} from "react-router-dom";
import numeral from "numeral";
import ApiRoutes from "../../../../../util/ApiRoutes";
import Dot11Service from "../../../../../services/Dot11Service";
import {advertisementAnomalyTypeToName} from "../AdvertisementAnomalyTypes";

const dot11Service = new Dot11Service();

export const EXCLUDED_BY = {
  BSSID: "bssid",
  FINGERPRINT: "fingerprint"
}

const EMPTY = {
  name: "",
  description: "",
  enabled: true,
  excluded_by: EXCLUDED_BY.BSSID,
  value: ""
};

const criteriaOf = (values) => {
  return {
    bssid: values.excluded_by === EXCLUDED_BY.BSSID ? values.value.trim() : null,
    fingerprint: values.excluded_by === EXCLUDED_BY.FINGERPRINT ? values.value.trim() : null
  }
}

const hasCriteria = (values) => {
  return values.value.trim() !== "";
}

export default function AdvertisementExclusionForm({organizationId, tenantId, initialValues = undefined,
                                                     editedUuid = undefined, submitText, onSubmit}) {

  const [values, setValues] = useState({...EMPTY, ...(initialValues ? initialValues : {})});

  const [impact, setImpact] = useState(null);
  const [criteriaError, setCriteriaError] = useState(null);
  const [previewFailed, setPreviewFailed] = useState(false);
  const [previewPending, setPreviewPending] = useState(false);

  const [isSubmitting, setIsSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState(null);

  const criteriaKey = JSON.stringify(criteriaOf(values));
  const byBssid = values.excluded_by === EXCLUDED_BY.BSSID;

  useEffect(() => {
    if (!hasCriteria(values)) {
      setImpact(null);
      setCriteriaError(null);
      setPreviewFailed(false);
      setPreviewPending(false);
      return;
    }

    let active = true;

    setPreviewPending(true);
    const timer = setTimeout(() => {
      dot11Service.previewAdvertisementExclusion(organizationId, tenantId, criteriaOf(values), editedUuid, (result) => {
        if (!active) {
          return;
        }

        setImpact(result);
        setCriteriaError(null);
        setPreviewFailed(false);
        setPreviewPending(false);
      }, (error) => {
        if (!active) {
          return;
        }

        const invalid = error && error.response && error.response.status === 422 && error.response.data;

        setImpact(null);
        setCriteriaError(invalid ? error.response.data.message : null);
        setPreviewFailed(!invalid);
        setPreviewPending(false);
      });
    }, 400);

    return () => {
      active = false;
      clearTimeout(timer);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [criteriaKey, organizationId, tenantId]);

  const update = (field) => (e) => {
    const value = e.target.type === "checkbox" ? e.target.checked : e.target.value;
    setValues({...values, [field]: value});
  }

  const excludeBy = (excludedBy) => () => {
    if (excludedBy !== values.excluded_by) {
      setValues({...values, excluded_by: excludedBy, value: ""});
    }
  }

  const existingExclusion = impact ? impact.existing_exclusion : null;

  // A preview that failed says nothing about the value. The node checks it again when the exclusion is saved.
  const formIsReady = () => {
    return values.name.trim().length > 0 && hasCriteria(values) && !criteriaError && !existingExclusion
        && !previewPending && !isSubmitting;
  }

  const submit = (e) => {
    e.preventDefault();

    if (!formIsReady()) {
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
      return (
          <div className="alert alert-secondary mb-0">
            {byBssid ? "Fill in a BSSID above." : "Fill in a fingerprint above."}
          </div>
      )
    }

    if (criteriaError) {
      return <div className="alert alert-danger mb-0">{criteriaError}</div>
    }

    if (previewFailed) {
      return (
          <div className="alert alert-warning mb-0">
            {byBssid ? "Could not check the BSSID." : "Could not check the fingerprint."}
          </div>
      )
    }

    if (previewPending || !impact) {
      return (
          <div className="alert alert-secondary mb-0">
            <i className="fa-solid fa-circle-notch fa-spin"></i> Checking recorded anomalies ...
          </div>
      )
    }

    if (existingExclusion) {
      return (
          <div className="alert alert-warning text-break mb-0">
            The exclusion{" "}
            <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.EXCLUSIONS.DETAILS(existingExclusion.uuid)}>
              <bdi>{existingExclusion.name}</bdi>
            </Link>{" "}
            covers this {byBssid ? "BSSID" : "fingerprint"} already.
            {existingExclusion.enabled ? null : " It is disabled."}
          </div>
      )
    }

    const anomalies = impact.matching_anomalies === 1
        ? "1 recorded anomaly is"
        : (impact.matching_anomalies === 0 ? "No recorded anomaly is"
            : numeral(impact.matching_anomalies).format("0,0") + " recorded anomalies are");

    return (
        <div className="alert alert-info mb-0">
          The exclusion applies to the {advertisementAnomalyTypeToName(impact.applies_to)} detection.{" "}
          {anomalies} about this {byBssid ? "BSSID" : "fingerprint"}. Recorded anomalies stay.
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
            Describe why this is expected, for example test equipment or the hotspots of a fleet.
          </div>
        </div>

        <div className="form-check mb-4">
          <input className="form-check-input" type="checkbox" id="exclusion-enabled"
                 checked={values.enabled} onChange={update("enabled")} />
          <label className="form-check-label" htmlFor="exclusion-enabled">Enabled</label>
        </div>

        <h5>Exclusion Criteria</h5>

        <div className="mb-3">
          <div className="form-check">
            <input className="form-check-input" type="radio" name="exclusion-excluded-by" id="exclusion-by-bssid"
                   checked={byBssid} onChange={excludeBy(EXCLUDED_BY.BSSID)} />
            <label className="form-check-label" htmlFor="exclusion-by-bssid">
              A BSSID, for the Multiple SSIDs detection
            </label>
          </div>

          <div className="form-check">
            <input className="form-check-input" type="radio" name="exclusion-excluded-by"
                   id="exclusion-by-fingerprint"
                   checked={!byBssid} onChange={excludeBy(EXCLUDED_BY.FINGERPRINT)} />
            <label className="form-check-label" htmlFor="exclusion-by-fingerprint">
              BSSIDs with a fingerprint, for the Beacon Swarm detection
            </label>
          </div>
        </div>

        <div className="mb-3">
          <label htmlFor="exclusion-value" className="form-label">{byBssid ? "BSSID" : "Fingerprint"}</label>
          <input type="text" className="form-control" id="exclusion-value"
                 placeholder={byBssid ? "AA:BB:CC:DD:EE:FF" : null}
                 value={values.value} onChange={update("value")} />
          <div className="form-text">
            {byBssid ?
                "The Multiple SSIDs detection leaves this BSSID out. Frames that someone else sends from "
                + "an excluded BSSID are not detected as a Multiple SSIDs anomaly."
                : "BSSIDs with an excluded fingerprint are not counted for beacon swarms, also not those of "
                + "a tool that sends with the same fingerprint. A fingerprint has 64 characters."}
          </div>
        </div>

        <h5 className="mt-2">Effect</h5>

        <div className="mb-3">{effect()}</div>

        {submitError ? <div className="alert alert-danger">{submitError}</div> : null}

        <button className="btn btn-primary" type="submit" disabled={!formIsReady()}>
          {isSubmitting ? <span><i className="fa-solid fa-circle-notch fa-spin"></i> Saving ...</span> : submitText}
        </button>
      </form>
  )

}
