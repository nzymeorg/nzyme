import React, {useState} from "react";
import Filters from "../../shared/filtering/Filters";
import AppliedFilterList from "../../shared/filtering/AppliedFilterList";
import reconstructFromNodeData from "../../shared/filtering/FilterReconstructor";
import {filtersToQueryParameters} from "../../shared/filtering/FilterQueryParameters";
import {filtersApplied} from "../../../util/Tools";
import monitorTypeToFilterFields from "../shared/MonitorFilterFields";
import {refusalMessage} from "../shared/MonitorFormat";

const EMPTY = {
  name: "",
  description: "",
  enabled: true,
  filters: {}
};

export default function MonitorExclusionForm({monitor, initialValues = undefined, withEnabled = false, submitText,
                                               onSubmit}) {

  const fields = monitorTypeToFilterFields(monitor.type);

  const [values, setValues] = useState({...EMPTY, ...(initialValues ? initialValues : {})});
  const [inputValid, setInputValid] = useState(true);

  const [isSubmitting, setIsSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState(null);

  const update = (field) => (e) => {
    const value = e.target.type === "checkbox" ? e.target.checked : e.target.value;
    setValues({...values, [field]: value});
  }

  const formIsReady = values.name.trim().length > 0 && filtersApplied(values.filters) && inputValid && !isSubmitting;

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
      filters: JSON.stringify(filtersToQueryParameters(values.filters))
    };

    onSubmit(payload, (error) => {
      setIsSubmitting(false);
      setSubmitError(refusalMessage(error, error && error.response && error.response.status === 403
        ? "You are not allowed to save this exclusion with these filters." : "Could not save the exclusion."));
    });
  }

  return (
    <div>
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
          Describe why this is expected, for example a server that is known to use an old protocol version.
        </div>
      </div>

      {withEnabled ?
        <div className="form-check mb-4">
          <input className="form-check-input" type="checkbox" id="exclusion-enabled"
                 checked={values.enabled} onChange={update("enabled")} />
          <label className="form-check-label" htmlFor="exclusion-enabled">Enabled</label>
        </div> : null}

      <h5>Filters of the Monitor</h5>

      <div className="mb-4">
        <AppliedFilterList filters={reconstructFromNodeData(JSON.parse(monitor.filters), fields)}
                           hideHeadline={true} />
      </div>

      <h5>Exclusion Criteria</h5>

      <p className="text-muted">
        The monitor does not count what matches these filters.
      </p>

      <div className="mb-3">
        <Filters embedded={true}
                 partOfForm={true}
                 filters={values.filters}
                 setFilters={(filters) => setValues((current) => ({...current, filters: filters ? filters : {}}))}
                 fields={fields}
                 onInputValidity={setInputValid}
                 onMonitorsReady={() => {}} />
      </div>

      {submitError ? <div className="alert alert-danger">{submitError}</div> : null}

      <button className="btn btn-primary" type="button" disabled={!formIsReady} onClick={submit}>
        {isSubmitting ? <span><i className="fa-solid fa-circle-notch fa-spin"></i> Saving ...</span> : submitText}
      </button>
    </div>
  )

}
