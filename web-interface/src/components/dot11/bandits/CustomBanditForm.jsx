import React, {useLayoutEffect, useRef, useState} from "react";
import numeral from "numeral";
import LoadingSpinner from "../../misc/LoadingSpinner";
import useBanditRuleOptions from "./useBanditRuleOptions";

const RULE_ID = /^[a-z0-9][a-z0-9._-]{0,63}$/;
const MAX_NAME_LENGTH = 128;

const OBSERVABLE_HELP = {
  fingerprint_high: "One fingerprint per line, at high resolution.",
  fingerprint_medium: "One fingerprint per line, at medium resolution.",
  fingerprint_low: "One fingerprint per line, at low resolution.",
  ssid: "One SSID per line.",
  oui_vendor: "One vendor name per line, as it is shown next to MAC addresses."
};

const BSSID_HELP = {
  equals: "One BSSID per line, like 00:13:37:A5:12:9C.",
  prefix: "The first one to five bytes per line, like 00:13:37.",
  suffix: "The last one to five bytes per line, like 12:9C.",
  glob: "One pattern per line, like 00:13:37:*.",
  regex: "One expression per line, for a BSSID written like 00:13:37:A5:12:9C."
};

const MATCH_HELP = {
  glob: "* stands for any number of characters and ? for one.",
  regex: "An expression is found anywhere in the value unless it is anchored with ^ and $. Backreferences, "
      + "lookarounds and possessive quantifiers are not possible."
};

const valuesHelp = (observable, match) => {
  if (!observable) {
    return null;
  }

  const what = observable === "bssid" ? BSSID_HELP[match] : OBSERVABLE_HELP[observable];

  return [what || "One value per line.", MATCH_HELP[match]].filter((sentence) => !!sentence).join(" ");
}

const MAX_VALUES_HEIGHT = 202;

function ValuesTextarea({value, ...props}) {
  const field = useRef(null);

  useLayoutEffect(() => {
    const fit = () => {
      if (field.current) {
        field.current.style.height = "auto";
        field.current.style.height = Math.min(MAX_VALUES_HEIGHT, field.current.scrollHeight + 2) + "px";
      }
    }

    fit();
    window.addEventListener("resize", fit);
    return () => window.removeEventListener("resize", fit);
  }, [value]);

  return <textarea ref={field} rows={1} value={value} style={{paddingTop: 4, paddingBottom: 4, minHeight: 34}}
                   {...props} />
}

const parseValues = (text) => text.split("\n").map((v) => v.trim()).filter((v) => v.length > 0);

const emptyCondition = () => ({observable: "", match: "", values: "", negate: false});

const emptyRule = () => ({id: "", description: "", conditions: [emptyCondition()]});

const formOf = (bandit) => {
  if (!bandit) {
    return {name: "", description: "", rules: [emptyRule()]};
  }

  return {
    name: bandit.name,
    description: bandit.description || "",
    rules: bandit.rules.length === 0 ? [emptyRule()] : bandit.rules.map((rule) => ({
      id: rule.id,
      description: rule.description || "",
      conditions: rule.conditions.map((condition) => ({
        observable: condition.observable,
        match: condition.match,
        values: condition.values.join("\n"),
        negate: condition.negate
      }))
    }))
  };
}

export default function CustomBanditForm({bandit = undefined, submitText, onSubmit}) {

  const options = useBanditRuleOptions();

  const [form, setForm] = useState(() => formOf(bandit));
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState(null);

  if (!options) {
    return <LoadingSpinner />
  }

  const observableOf = (key) => options.observables.find((o) => o.key === key);
  const matchTypesOf = (key) => (observableOf(key) || {match_types: []}).match_types;
  const fixedValuesOf = (key) => {
    const observable = observableOf(key);
    return observable && observable.values.length > 0 ? observable.values : null;
  }

  const set = (field) => (e) => setForm((previous) => ({...previous, [field]: e.target.value}));

  const setRules = (change) => setForm((previous) => ({...previous, rules: change(previous.rules)}));

  const setRule = (ruleIndex, change) => {
    setRules((rules) => rules.map((rule, i) => i === ruleIndex ? change(rule) : rule));
  }

  const setCondition = (ruleIndex, index, change) => {
    setRule(ruleIndex, (rule) => ({
      ...rule,
      conditions: rule.conditions.map((condition, i) => i === index ? change(condition) : condition)
    }));
  }

  const setObservable = (ruleIndex, index, key) => {
    setCondition(ruleIndex, index, (condition) => {
      const possible = matchTypesOf(key).map((m) => m.key);
      const fixed = fixedValuesOf(key);

      return {
        ...condition,
        observable: key,
        match: possible.includes(condition.match) ? condition.match : (possible[0] || ""),
        values: fixed ? (fixed.length === 1 ? fixed[0] : "") : (fixedValuesOf(condition.observable) ? "" : condition.values)
      };
    });
  }

  const toggleFixedValue = (ruleIndex, index, value) => {
    setCondition(ruleIndex, index, (condition) => {
      const current = parseValues(condition.values);
      const next = current.includes(value) ? current.filter((v) => v !== value) : [...current, value];
      return {...condition, values: next.join("\n")};
    });
  }

  const ruleIds = form.rules.map((rule) => rule.id.trim());

  const rules = form.rules.map((rule) => {
    const id = rule.id.trim();
    const idInvalid = id !== "" && !RULE_ID.test(id);
    const idTwice = id !== "" && ruleIds.filter((other) => other === id).length > 1;

    const conditions = rule.conditions.map((condition) => {
      const values = parseValues(condition.values);
      const tooManyValues = values.length > options.max_values;

      return {
        observable: condition.observable,
        match: condition.match,
        values: values,
        negate: condition.negate,
        tooManyValues: tooManyValues,
        complete: condition.observable !== "" && condition.match !== "" && values.length > 0 && !tooManyValues
      };
    });

    const onlyNegated = conditions.length > 0 && conditions.every((c) => c.negate);

    return {
      id: id,
      description: rule.description.trim(),
      conditions: conditions,
      idInvalid: idInvalid,
      idTwice: idTwice,
      onlyNegated: onlyNegated,
      complete: RULE_ID.test(id) && !idTwice && conditions.length > 0 && conditions.every((c) => c.complete)
          && !onlyNegated
    };
  });

  const formIsReady = form.name.trim().length > 0 && rules.length > 0 && rules.every((rule) => rule.complete)
      && !isSubmitting;

  const submit = (e) => {
    e.preventDefault();

    if (!formIsReady) {
      return;
    }

    setIsSubmitting(true);
    setSubmitError(null);

    const payload = {
      name: form.name.trim(),
      description: form.description.trim(),
      rules: rules.map((rule) => ({
        id: rule.id,
        description: rule.description === "" ? null : rule.description,
        conditions: rule.conditions.map((condition) => ({
          observable: condition.observable,
          match: condition.match,
          values: condition.values,
          negate: condition.negate
        }))
      }))
    };

    onSubmit(payload, (error) => {
      setIsSubmitting(false);
      if (error && error.response && error.response.status === 422 && error.response.data) {
        setSubmitError(error.response.data.message);
      } else {
        setSubmitError("Could not save the bandit.");
      }
    });
  }

  const removeCondition = (e, ruleIndex, index) => {
    e.preventDefault();
    setRule(ruleIndex, (r) => ({...r, conditions: r.conditions.filter((_, i) => i !== index)}));
  }

  const removeRule = (e, ruleIndex) => {
    e.preventDefault();
    setRules((all) => all.filter((_, i) => i !== ruleIndex));
  }

  const valuesField = (ruleIndex, condition, index, id) => {
    const raw = form.rules[ruleIndex].conditions[index];
    const fixed = fixedValuesOf(condition.observable);

    if (fixed) {
      return (
          <React.Fragment>
            {fixed.map((value) => {
              return (
                  <div key={value} className="form-check">
                    <input type="checkbox" className="form-check-input" id={id + "-value-" + value}
                           checked={condition.values.includes(value)}
                           onChange={() => toggleFixedValue(ruleIndex, index, value)} />
                    <label className="form-check-label" htmlFor={id + "-value-" + value}>{value}</label>
                  </div>
              )
            })}
            <div className="form-text">The tap detects these devices by itself and reports them to Nzyme.</div>
          </React.Fragment>
      )
    }

    const help = valuesHelp(condition.observable, condition.match);

    return (
        <React.Fragment>
          <ValuesTextarea className={"form-control" + (condition.tooManyValues ? " is-invalid" : "")}
                          id={id + "-values"} aria-label="Values" spellCheck={false} value={raw.values}
                          disabled={condition.observable === ""}
                          onChange={(e) => setCondition(ruleIndex, index, (c) => ({...c, values: e.target.value}))} />
          {condition.tooManyValues ?
              <div className="invalid-feedback">
                No more than {numeral(options.max_values).format("0,0")} values.
              </div> : null}
          {help ? <div className="form-text">{help}</div> : null}
        </React.Fragment>
    )
  }

  const conditionRow = (rule, ruleIndex, condition, index) => {
    const id = "bandit-rule-" + ruleIndex + "-condition-" + index;

    return (
        <tr key={index}>
          <td className="ps-0">
            <select className="form-select" id={id + "-negate"} aria-label="Condition"
                    value={condition.negate ? "true" : "false"}
                    onChange={(e) => setCondition(ruleIndex, index, (c) => ({...c, negate: e.target.value === "true"}))}>
              <option value="false">Must match</option>
              <option value="true">Must not match</option>
            </select>
          </td>
          <td>
            <select className="form-select" id={id + "-observable"} aria-label="Observable"
                    value={condition.observable}
                    onChange={(e) => setObservable(ruleIndex, index, e.target.value)}>
              <option value="">Select an observable</option>
              {options.observables.map((o) => <option key={o.key} value={o.key}>{o.title}</option>)}
            </select>
          </td>
          <td>
            <select className="form-select" id={id + "-match"} aria-label="Match" value={condition.match}
                    disabled={condition.observable === ""}
                    onChange={(e) => setCondition(ruleIndex, index, (c) => ({...c, match: e.target.value}))}>
              {condition.observable === "" ? <option value=""></option> : null}
              {matchTypesOf(condition.observable).map((m) => <option key={m.key} value={m.key}>{m.title}</option>)}
            </select>
          </td>
          <td>{valuesField(ruleIndex, condition, index, id)}</td>
          <td className="pe-0 text-end text-nowrap" style={{paddingTop: 12}}>
            {rule.conditions.length > 1 ?
                <a href="#" onClick={(e) => removeCondition(e, ruleIndex, index)}>Remove</a> : null}
          </td>
        </tr>
    )
  }

  return (
      <form onSubmit={submit}>
        <div className="mb-3">
          <label htmlFor="bandit-name" className="form-label">Name</label>
          <input type="text" className="form-control" id="bandit-name" maxLength={MAX_NAME_LENGTH}
                 value={form.name} onChange={set("name")} />
        </div>

        <div className="mb-4">
          <label htmlFor="bandit-description" className="form-label">Description <small>Optional</small></label>
          <textarea className="form-control" id="bandit-description" rows={3}
                    maxLength={options.max_description_length}
                    value={form.description} onChange={set("description")} />
          <div className="form-text">The description is shown with every detection and alert of this bandit.</div>
        </div>

        <h5>Rules</h5>

        <p className="text-muted">
          The bandit is detected at a BSSID when one of its rules matches. A rule matches when all of its conditions
          do, and a condition when one of its values does. A bandit can have up to {options.max_rules} rules, and a
          rule up to {options.max_conditions} conditions.
        </p>

        {rules.map((rule, ruleIndex) => {
          const id = "bandit-rule-" + ruleIndex;

          return (
              <div key={ruleIndex} className="border rounded p-3 mb-3">
                <div className="d-flex justify-content-between align-items-baseline mb-3">
                  <h6 className="mb-0">Rule {ruleIndex + 1}</h6>
                  {rules.length > 1 ? <a href="#" onClick={(e) => removeRule(e, ruleIndex)}>Remove Rule</a> : null}
                </div>

                <div className="row mb-3">
                  <div className="col-md-3">
                    <label htmlFor={id + "-id"} className="form-label">Rule ID</label>
                    <input type="text" id={id + "-id"}
                           className={"form-control" + (rule.idInvalid || rule.idTwice ? " is-invalid" : "")}
                           value={form.rules[ruleIndex].id} maxLength={64} placeholder="fingerprint"
                           onChange={(e) => setRule(ruleIndex, (r) => ({...r, id: e.target.value}))} />
                    {rule.idInvalid ?
                        <div className="invalid-feedback">
                          Lower-case letters, digits, dots, dashes and underscores only.
                        </div> : null}
                    {rule.idTwice && !rule.idInvalid ?
                        <div className="invalid-feedback">This ID is used twice.</div> : null}
                  </div>

                  <div className="col-md-9">
                    <label htmlFor={id + "-description"} className="form-label">
                      Description <small>Optional</small>
                    </label>
                    <input type="text" className="form-control" id={id + "-description"}
                           maxLength={options.max_description_length}
                           value={form.rules[ruleIndex].description}
                           onChange={(e) => setRule(ruleIndex, (r) => ({...r, description: e.target.value}))} />
                  </div>
                </div>

                <table className="table table-sm table-borderless align-top mb-2" style={{tableLayout: "fixed"}}>
                  <thead>
                  <tr>
                    <th className="ps-0 fw-normal" style={{width: 170}}>Condition</th>
                    <th className="fw-normal" style={{width: "25%"}}>Observable</th>
                    <th className="fw-normal" style={{width: "21%"}}>Match</th>
                    <th className="fw-normal">Values</th>
                    <th style={{width: 70}}>&nbsp;</th>
                  </tr>
                  </thead>
                  <tbody>
                  {rule.conditions.map((condition, index) => conditionRow(rule, ruleIndex, condition, index))}
                  </tbody>
                </table>

                {rule.onlyNegated ?
                    <div className="text-danger mb-2">A rule needs at least one condition that must match.</div>
                    : null}

                <button type="button" className="btn btn-sm btn-outline-secondary"
                        disabled={rule.conditions.length >= options.max_conditions}
                        onClick={() => setRule(ruleIndex, (r) => ({
                          ...r, conditions: [...r.conditions, emptyCondition()]
                        }))}>
                  Add Condition
                </button>
              </div>
          )
        })}

        <div className="mb-4">
          <button type="button" className="btn btn-sm btn-outline-secondary"
                  disabled={rules.length >= options.max_rules}
                  onClick={() => setRules((all) => [...all, emptyRule()])}>
            Add Rule
          </button>
        </div>

        {submitError ? <div className="alert alert-danger">{submitError}</div> : null}

        <button className="btn btn-primary" type="submit" disabled={!formIsReady}>
          {isSubmitting ? <span><i className="fa-solid fa-circle-notch fa-spin"></i> Saving ...</span> : submitText}
        </button>
      </form>
  )

}
