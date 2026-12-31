import React, {useEffect, useState} from "react";
import {Link} from "react-router-dom";
import numeral from "numeral";
import ApiRoutes from "../../../../../util/ApiRoutes";
import {isValidMACAddress} from "../../../../../util/Tools";
import Dot11Service from "../../../../../services/Dot11Service";
import DeviceDefinitionPicker from "./DeviceDefinitionPicker";

const dot11Service = new Dot11Service();

const EMPTY = {
  name: "",
  description: "",
  enabled: true,
  definition: null,
  bssid: ""
};

const criteriaOf = (values) => {
  return {
    definition_id: values.definition ? values.definition.id : null,
    bssid: values.bssid.trim() === "" ? null : values.bssid.trim()
  }
}

const hasCriteria = (values) => {
  const criteria = criteriaOf(values);
  return Boolean(criteria.definition_id || criteria.bssid);
}

const bssidIsValid = (values) => values.bssid.trim() === "" || isValidMACAddress(values.bssid);

export default function DeviceExclusionForm({organizationId, tenantId, initialValues = undefined,
                                              editedUuid = undefined, submitText, onSubmit}) {

  const [values, setValues] = useState({...EMPTY, ...(initialValues ? initialValues : {})});

  const [impact, setImpact] = useState(null);
  const [criteriaError, setCriteriaError] = useState(null);
  const [previewFailed, setPreviewFailed] = useState(false);
  const [previewPending, setPreviewPending] = useState(false);

  const [isSubmitting, setIsSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState(null);

  const criteria = criteriaOf(values);
  const criteriaKey = JSON.stringify(criteria);
  const checkable = hasCriteria(values) && bssidIsValid(values);

  useEffect(() => {
    setImpact(null);
    setCriteriaError(null);
    setPreviewFailed(false);

    if (!checkable) {
      setPreviewPending(false);
      return undefined;
    }

    let active = true;

    setPreviewPending(true);
    const timer = setTimeout(() => {
      dot11Service.previewDeviceExclusion(organizationId, tenantId, criteriaOf(values), editedUuid, (result) => {
        if (!active) {
          return;
        }

        setImpact(result);
        setPreviewPending(false);
      }, (error) => {
        if (!active) {
          return;
        }

        const invalid = error && error.response && error.response.status === 422 && error.response.data;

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
  }, [criteriaKey, checkable, organizationId, tenantId]);

  const update = (field) => (e) => {
    const value = e.target.type === "checkbox" ? e.target.checked : e.target.value;
    setValues({...values, [field]: value});
  }

  const existingExclusion = impact ? impact.existing_exclusion : null;

  // A preview that failed says nothing about the criteria. The node checks them again when the exclusion is saved.
  const formIsReady = values.name.trim().length > 0 && checkable && !criteriaError && !existingExclusion
      && !previewPending && !isSubmitting;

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
      return <div className="alert alert-secondary mb-0">Select a device definition or fill in a BSSID.</div>
    }

    if (!bssidIsValid(values)) {
      return <div className="alert alert-secondary mb-0">Correct the marked field.</div>
    }

    if (criteriaError) {
      return <div className="alert alert-danger mb-0">{criteriaError}</div>
    }

    if (previewFailed) {
      return <div className="alert alert-warning mb-0">Could not check the exclusion criteria.</div>
    }

    if (previewPending || !impact) {
      return (
          <div className="alert alert-secondary mb-0">
            <i className="fa-solid fa-circle-notch fa-spin"></i> Checking recorded recognitions ...
          </div>
      )
    }

    if (existingExclusion) {
      return (
          <div className="alert alert-warning text-break mb-0">
            The exclusion{" "}
            <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.EXCLUSIONS.DETAILS(existingExclusion.uuid)}>
              <bdi>{existingExclusion.name}</bdi>
            </Link>{" "}
            has the same exclusion criteria.
            {existingExclusion.enabled ? null : " It is disabled."}
          </div>
      )
    }

    const matching = impact.matching_recognitions === 1
        ? "1 recorded recognition matches"
        : (impact.matching_recognitions === 0 ? "No recorded recognition matches"
            : numeral(impact.matching_recognitions).format("0,0") + " recorded recognitions match");

    return (
        <div className="alert alert-info text-break mb-0">
          {criteria.bssid ? <span>The BSSID <bdi>{criteria.bssid.toUpperCase()}</bdi> is</span> : "BSSIDs are"}{" "}
          no longer recognized as{" "}
          {values.definition ? <span>the device &quot;<bdi>{values.definition.name}</bdi>&quot;</span> : "a device"}.{" "}
          {matching}. Recorded recognitions stay.
        </div>
    )
  }

  return (
      <form onSubmit={submit}>
        <div className="mb-3">
          <label htmlFor="exclusion-name" className="form-label">Name</label>
          <input type="text" className="form-control" id="exclusion-name" maxLength={255}
                 value={values.name} onChange={update("name")} />
        </div>

        <div className="mb-3">
          <label htmlFor="exclusion-description" className="form-label">Description <small>Optional</small></label>
          <textarea className="form-control" id="exclusion-description" rows={2} maxLength={2000}
                    value={values.description} onChange={update("description")} />
          <div className="form-text">
            Describe why this is expected, for example a BSSID that a device definition matches by mistake.
          </div>
        </div>

        <div className="form-check mb-4">
          <input className="form-check-input" type="checkbox" id="exclusion-enabled"
                 checked={values.enabled} onChange={update("enabled")} />
          <label className="form-check-label" htmlFor="exclusion-enabled">Enabled</label>
        </div>

        <h5>Exclusion Criteria</h5>

        <p className="text-muted">
          The exclusion applies to a BSSID that matches everything filled in here. A field that is left empty
          matches everything.
        </p>

        <div className="mb-3">
          <label htmlFor="exclusion-definition" className="form-label">
            Device Definition <small>Optional</small>
          </label>
          <DeviceDefinitionPicker id="exclusion-definition"
                                  selected={values.definition}
                                  onSelect={(definition) => setValues({...values, definition: definition})} />
          <div className="form-text">
            With only a device definition, no BSSID is recognized as that device. If the device definition is a
            bandit, it is not detected as that bandit either.
          </div>
        </div>

        <div className="mb-3">
          <label htmlFor="exclusion-bssid" className="form-label">BSSID <small>Optional</small></label>
          <input type="text" className={"form-control" + (bssidIsValid(values) ? "" : " is-invalid")}
                 id="exclusion-bssid" placeholder="AA:BB:CC:DD:EE:FF"
                 value={values.bssid} onChange={update("bssid")} />
          <div className="invalid-feedback">A BSSID is written like AA:BB:CC:DD:EE:FF.</div>
          <div className="form-text">With only a BSSID, the BSSID is not recognized as any device.</div>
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
