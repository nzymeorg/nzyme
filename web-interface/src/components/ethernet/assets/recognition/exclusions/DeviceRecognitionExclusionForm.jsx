import React, {useEffect, useState} from "react";
import DeviceRecognitionService from "../../../../../services/ethernet/DeviceRecognitionService";
import SegmentationService from "../../../../../services/ethernet/SegmentationService";
import LoadingSpinner from "../../../../misc/LoadingSpinner";
import DeviceRecognitionExclusionImpact from "./DeviceRecognitionExclusionImpact";

const deviceRecognitionService = new DeviceRecognitionService();
const segmentationService = new SegmentationService();

export const EFFECTS = ["RECOGNITION", "ALERT"];

const EFFECT_TITLES = {
  RECOGNITION: "Do not recognize",
  ALERT: "Do not alert"
};

const EFFECT_EXPLANATIONS = {
  RECOGNITION: "Covered assets are not recognized as the devices of this exclusion.",
  ALERT: "Covered assets are still recognized as the devices of this exclusion, but raise no vampire alert for them."
};

export function effectTitle(effect) {
  return EFFECT_TITLES[effect] ? EFFECT_TITLES[effect] : effect;
}

export function effectExplanation(effect) {
  return EFFECT_EXPLANATIONS[effect] ? EFFECT_EXPLANATIONS[effect] : null;
}

const MAX_DEFINITION_RESULTS = 10;

const EMPTY = {
  name: "",
  description: "",
  enabled: true,
  effect: "",
  mac: "",
  address_cidr: "",
  segment_uuid: "",
  definitions: [],
  categories: []
};

const assetCriteriaOf = (values) => {
  return {
    mac: values.mac,
    address_cidr: values.address_cidr,
    segment_uuid: values.segment_uuid ? values.segment_uuid : null
  }
}

const hasAssetCriteria = (values) => {
  return values.mac.trim() !== "" || values.address_cidr.trim() !== "" || values.segment_uuid !== "";
}

function DefinitionSearch({organizationId, tenantId, vampiresOnly, selectedIds, onSelect}) {

  const [query, setQuery] = useState("");
  const [found, setFound] = useState(null);

  const more = found ? found.total - found.definitions.length : 0;

  useEffect(() => {
    setFound(null);
    if (query.trim().length < 2) {
      return;
    }

    let current = true;
    const timer = setTimeout(() => {
      deviceRecognitionService.findAllDefinitions(organizationId, tenantId, null, vampiresOnly, query.trim(),
        MAX_DEFINITION_RESULTS, 0, (result) => {
          if (current) {
            setFound(result);
          }
        });
    }, 300);

    return () => {
      current = false;
      clearTimeout(timer);
    };
  }, [query, vampiresOnly, organizationId, tenantId]);

  return (
    <React.Fragment>
      <input type="text" className="form-control" id="exclusion-definition-search" autoComplete="off"
             maxLength={128}
             aria-label={vampiresOnly ? "Search vampire definitions" : "Search definitions"}
             placeholder={vampiresOnly ? "Name, vendor or ID of a vampire definition" : "Name, vendor or ID of a definition"}
             value={query} onChange={(e) => setQuery(e.target.value)}
             onKeyDown={(e) => {
               if (e.key === "Enter") {
                 e.preventDefault();
               }
             }} />

      {found && found.definitions.length === 0 ?
        <div className="form-text">
          {vampiresOnly ? "No vampire definition matches the search." : "No definition matches the search."}
        </div> : null}

      {found && found.definitions.length > 0 ?
        <div className="list-group mt-1">
          {found.definitions.map((d) => {
            return (
              <button key={d.id} type="button" className="list-group-item list-group-item-action p-2"
                      disabled={selectedIds.includes(d.id)}
                      onClick={() => onSelect({id: d.id, name: d.name, vampire: d.vampire})}>
                <div>{d.name}</div>
                <small className="text-muted">
                  {[d.category ? d.category.name : null, d.vendor].filter((v) => v).join(", ")}
                </small>
              </button>
            )
          })}
        </div> : null}

      {more > 0 ?
        <div className="form-text">
          The search matches {more === 1 ? "1 more definition" : more + " more definitions"}. Type more to narrow
          it down.
        </div> : null}
    </React.Fragment>
  )

}

export default function DeviceRecognitionExclusionForm({organizationId, tenantId, initialValues = undefined,
                                                         submitText, onSubmit}) {

  const [values, setValues] = useState({...EMPTY, ...(initialValues ? initialValues : {})});

  const [status, setStatus] = useState(null);
  const [categories, setCategories] = useState(null);
  const [segments, setSegments] = useState(null);

  const [impact, setImpact] = useState(null);
  const [criteriaError, setCriteriaError] = useState(null);
  const [previewPending, setPreviewPending] = useState(false);

  const [isSubmitting, setIsSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState(null);

  const criteriaKey = JSON.stringify(assetCriteriaOf(values));

  useEffect(() => {
    let current = true;

    setStatus(null);
    setCategories(null);
    setSegments(null);

    deviceRecognitionService.getStatus(organizationId, tenantId, (result) => {
      if (current) {
        setStatus(result);
      }
    });
    deviceRecognitionService.findAllCategories(organizationId, tenantId, (result) => {
      if (current) {
        setCategories(result);
      }
    });
    segmentationService.findSelectorOptions(organizationId, tenantId, (options) => {
      if (current) {
        setSegments(options.segments);
      }
    });

    return () => { current = false; };
  }, [organizationId, tenantId]);

  useEffect(() => {
    if (!hasAssetCriteria(values)) {
      setImpact(null);
      setCriteriaError(null);
      setPreviewPending(false);
      return;
    }

    let current = true;

    setPreviewPending(true);
    const timer = setTimeout(() => {
      // Which assets are covered does not depend on the effect, but the call requires one.
      deviceRecognitionService.previewExclusion(organizationId, tenantId,
        {effect: EFFECTS[0], ...assetCriteriaOf(values)}, (result) => {
          if (!current) {
            return;
          }

          setImpact(result);
          setCriteriaError(null);
          setPreviewPending(false);
        }, (error) => {
          if (!current) {
            return;
          }

          setImpact(null);
          setPreviewPending(false);
          if (error && error.response && error.response.status === 422 && error.response.data) {
            setCriteriaError(error.response.data.message);
          } else {
            setCriteriaError("Could not check the criteria.");
          }
        });
    }, 400);

    return () => {
      current = false;
      clearTimeout(timer);
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [criteriaKey, organizationId, tenantId]);

  const update = (field) => (e) => {
    const value = e.target.type === "checkbox" ? e.target.checked : e.target.value;
    setValues({...values, [field]: value});
  }

  // Only vampires raise alerts. What was selected for the other effect and is none would never match.
  const setEffect = (effect) => {
    if (effect !== "ALERT") {
      setValues({...values, effect: effect});
      return;
    }

    setValues({
      ...values,
      effect: effect,
      definitions: values.definitions.filter((d) => d.vampire !== false),
      categories: values.categories.filter((s) => !categories || !categories.some((c) => c.id === s.id && c.vampires === 0))
    });
  }

  const addDefinition = (definition) => {
    if (values.definitions.some((d) => d.id === definition.id)) {
      return;
    }

    setValues({...values, definitions: [...values.definitions, definition]});
  }

  const removeDefinition = (e, id) => {
    e.preventDefault();
    setValues({...values, definitions: values.definitions.filter((d) => d.id !== id)});
  }

  const toggleCategory = (category) => (e) => {
    const selected = values.categories.filter((c) => c.id !== category.id);
    if (e.target.checked) {
      selected.push({id: category.id, name: category.name});
    }

    setValues({...values, categories: selected});
  }

  const formIsReady = () => {
    return values.name.trim().length > 0 && EFFECTS.includes(values.effect) && hasAssetCriteria(values)
      && !criteriaError && !previewPending && !isSubmitting;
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
      effect: values.effect,
      ...assetCriteriaOf(values),
      definition_ids: values.definitions.map((d) => d.id),
      category_ids: values.categories.map((c) => c.id)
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

  const segmentGroup = (label, kind) => {
    const ofKind = segments.filter((s) => s.kind === kind);
    if (ofKind.length === 0) {
      return null;
    }

    return (
      <optgroup label={label}>
        {ofKind.map((s) => <option key={s.uuid} value={s.uuid}>{s.name}</option>)}
      </optgroup>
    )
  }

  const segmentInput = () => {
    if (!segments) {
      return <LoadingSpinner />
    }

    return (
      <React.Fragment>
        <select className="form-select" id="exclusion-segment" value={values.segment_uuid}
                onChange={update("segment_uuid")}>
          <option value="">No segment</option>
          {values.segment_uuid && !segments.some((s) => s.uuid === values.segment_uuid) ?
            <option value={values.segment_uuid}>Deleted segment</option> : null}
          {segmentGroup("Segments", "INTERNAL")}
          {segmentGroup("External Networks", "EXTERNAL")}
        </select>
        <div className="form-text">
          {segments.length === 0 ? "No segments are defined."
            : "The exclusion covers assets that recently used an address in the segment."}
        </div>
      </React.Fragment>
    )
  }

  const definitionsInput = () => {
    if (!status) {
      return <LoadingSpinner />
    }

    if (!status.available) {
      return <div className="form-text">No device definitions are available.</div>
    }

    return (
      <React.Fragment>
        <DefinitionSearch organizationId={organizationId}
                          tenantId={tenantId}
                          vampiresOnly={values.effect === "ALERT"}
                          selectedIds={values.definitions.map((d) => d.id)}
                          onSelect={addDefinition} />
        <div className="form-text">
          A definition includes the definitions below it.
          {values.effect === "ALERT" ? " The search only finds vampire definitions." : null}
        </div>
      </React.Fragment>
    )
  }

  const categoriesInput = () => {
    if (!categories) {
      return <LoadingSpinner />
    }

    const offered = categories.filter((c) => {
      return values.effect !== "ALERT" || c.vampires > 0 || values.categories.some((s) => s.id === c.id);
    });

    // Selected categories that the definitions no longer have stay listed so that they can be removed.
    const unknown = values.categories.filter((s) => !categories.some((c) => c.id === s.id));

    if (offered.length === 0 && unknown.length === 0) {
      return <div className="form-text">No device categories are available.</div>
    }

    return (
      <React.Fragment>
        {[...offered, ...unknown].map((category) => {
          return (
            <div className="form-check" key={category.id}>
              <input className="form-check-input" type="checkbox" id={"exclusion-category-" + category.id}
                     checked={values.categories.some((s) => s.id === category.id)}
                     onChange={toggleCategory(category)} />
              <label className="form-check-label" htmlFor={"exclusion-category-" + category.id}>
                {category.name ? category.name : <span className="machine-data">{category.id}</span>}
              </label>
            </div>
          )
        })}
        {values.effect === "ALERT" ?
          <div className="form-text">Only categories that contain vampire definitions are listed.</div> : null}
      </React.Fragment>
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
          Why the exclusion exists, for example the approved KVM devices of a lab network or an asset that is
          recognized wrongly.
        </div>
      </div>

      <div className="form-check mb-4">
        <input className="form-check-input" type="checkbox" id="exclusion-enabled"
               checked={values.enabled} onChange={update("enabled")} />
        <label className="form-check-label" htmlFor="exclusion-enabled">Enabled</label>
      </div>

      <h5>Effect</h5>

      <div className="mb-4">
        {EFFECTS.map((effect) => {
          return (
            <div className="form-check mb-2" key={effect}>
              <input className="form-check-input" type="radio" name="exclusion-effect" id={"exclusion-effect-" + effect}
                     value={effect} checked={values.effect === effect} onChange={() => setEffect(effect)} />
              <label className="form-check-label" htmlFor={"exclusion-effect-" + effect}>
                {effectTitle(effect)}
              </label>
              <div className="form-text mt-0">{effectExplanation(effect)}</div>
            </div>
          )
        })}
      </div>

      <h5>Exclusion Criteria</h5>
      <p className="text-muted">
        At least one criterion is required, and an asset has to match every criterion that is filled in.
      </p>

      <div className="row">
        <div className="col-md-4 mb-3">
          <label htmlFor="exclusion-mac" className="form-label">MAC Address or Vendor Prefix</label>
          <input type="text" className="form-control" id="exclusion-mac"
                 placeholder="AA:BB:CC:DD:EE:FF"
                 value={values.mac} onChange={update("mac")} />
          <div className="form-text">
            A full MAC address like <code>AA:BB:CC:DD:EE:FF</code> covers one asset. A vendor prefix like{' '}
            <code>AA:BB:CC</code> covers every device of that vendor.
          </div>
        </div>

        <div className="col-md-4 mb-3">
          <label htmlFor="exclusion-address-cidr" className="form-label">Network</label>
          <input type="text" className="form-control" id="exclusion-address-cidr"
                 placeholder="10.0.0.0/8"
                 value={values.address_cidr} onChange={update("address_cidr")} />
          <div className="form-text">
            A network in CIDR notation like <code>10.0.0.0/8</code> or <code>2001:db8::/32</code>. The exclusion
            covers assets that recently used an address in it.
          </div>
        </div>

        <div className="col-md-4 mb-3">
          <label htmlFor="exclusion-segment" className="form-label">Segment</label>
          {segmentInput()}
        </div>
      </div>

      <h5 className="mt-2">Devices</h5>
      <p className="text-muted">
        The exclusion can be limited to device definitions and categories. It covers every device when both lists
        are empty.
      </p>

      <div className="row">
        <div className="col-md-6 mb-3">
          <label htmlFor="exclusion-definition-search" className="form-label">Definitions <small>Optional</small></label>

          {values.definitions.length > 0 ?
            <table className="table table-sm table-hover mb-2">
              <tbody>
              {values.definitions.map((d) => {
                return (
                  <tr key={d.id}>
                    <td>{d.name ? d.name : <span className="machine-data">{d.id}</span>}</td>
                    <td className="text-end"><a href="#" onClick={(e) => removeDefinition(e, d.id)}>Remove</a></td>
                  </tr>
                )
              })}
              </tbody>
            </table> : null}

          {definitionsInput()}
        </div>

        <div className="col-md-6 mb-3">
          <label className="form-label">Categories <small>Optional</small></label>
          {categoriesInput()}
        </div>
      </div>

      <h5 className="mt-2">Covered Assets</h5>

      <div className="mb-3">
        {!hasAssetCriteria(values) ?
          <div className="alert alert-secondary mb-0">
            Fill in a MAC address, a vendor prefix, a network or a segment above.
          </div>
          : criteriaError ?
            <div className="alert alert-danger mb-0">{criteriaError}</div>
            : previewPending ?
              <div className="alert alert-secondary mb-0">
                <i className="fa-solid fa-circle-notch fa-spin"></i> Checking known assets ...
              </div>
              : <DeviceRecognitionExclusionImpact impact={impact} />}
      </div>

      {submitError ? <div className="alert alert-danger">{submitError}</div> : null}

      <button className="btn btn-primary" type="submit" disabled={!formIsReady()}>
        {isSubmitting ? <span><i className="fa-solid fa-circle-notch fa-spin"></i> Saving ...</span> : submitText}
      </button>
    </form>
  )

}
