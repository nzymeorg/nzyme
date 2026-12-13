import React, {useContext, useEffect, useState} from "react";
import Dot11Service from "../../../services/Dot11Service";
import {TapContext} from "../../../App";
import LoadingSpinner from "../../misc/LoadingSpinner";
import {fieldTitle, isUnset} from "./FingerprintFields";

const dot11Service = new Dot11Service();

const value = (text) => {
  if (text === null || text === undefined) {
    return <span className="text-muted">Not present</span>
  }

  return text === "" ? <span className="text-muted">None</span> : text;
}

/*
 * Of two fingerprints as the selected taps reported them, or of an unexpected fingerprint alert and its closest
 * expected fingerprint, which does not depend on the taps a user has access to.
 */
export default function FingerprintComparison({left, right, alertUuid, leftTitle, rightTitle, taps, onShareable}) {

  const tapContext = useContext(TapContext);
  const selectedTaps = taps ? taps : tapContext.taps;
  const tapsKey = Array.isArray(selectedTaps) ? selectedTaps.join(",") : selectedTaps;

  const [comparison, setComparison] = useState(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    const controller = new AbortController();

    const loaded = (response) => {
      setComparison(response);
      if (onShareable) {
        onShareable(response.shareable);
      }
    }

    setComparison(null);
    setFailed(false);
    if (alertUuid) {
      dot11Service.compareFingerprintsOfAlert(alertUuid, loaded, () => setFailed(true), controller.signal);
    } else {
      dot11Service.compareFingerprints(left, right, selectedTaps, loaded, () => setFailed(true), controller.signal);
    }

    return () => controller.abort();
  }, [left, right, alertUuid, tapsKey]);

  if (failed) {
    return <div className="alert alert-warning mb-0">Could not compare fingerprints.</div>
  }

  if (!comparison) {
    return <LoadingSpinner />
  }

  if (!comparison.left_parameters_known || !comparison.right_parameters_known) {
    const unknown = !comparison.left_parameters_known ? comparison.left : comparison.right;

    return (
        <div className="alert alert-info mb-0">
          The parameters of fingerprint <span className="machine-data text-break">{unknown}</span> are not known.
        </div>
    )
  }

  const differing = comparison.parameters.filter((parameter) => parameter.differs);

  // A bit that one fingerprint does not hold and the other does not set is no difference worth a row.
  const differingFields = (parameter) => parameter.differing_fields
      .filter((field) => !(isUnset(field.left) && isUnset(field.right)));

  if (differing.length === 0) {
    return <div className="alert alert-info mb-0">The fingerprints are built from the same parameters.</div>
  }

  const leftOutAt = (parameter) => {
    const resolutions = comparison.resolutions
        .filter((resolution) => resolution.excluded_parameters.some((excluded) => excluded.parameter === parameter.parameter))
        .map((resolution) => resolution.title);

    return resolutions.length === 0 ? <span className="text-muted">No resolution</span> : resolutions.join(", ");
  }

  const matching = comparison.resolutions.filter((resolution) => resolution.matches).map((resolution) => resolution.title);

  const withFields = differing.some((parameter) => differingFields(parameter).length > 0);

  const rows = (parameter) => {
    const fields = differingFields(parameter);

    if (fields.length === 0) {
      // Two elements can differ in bytes that mean nothing to the decoder. Their bytes then show the difference.
      const summarized = parameter.left_summary && parameter.right_summary
          && parameter.left_summary !== parameter.right_summary;

      return (
          <tr key={parameter.parameter}>
            <td colSpan={withFields ? 2 : 1}>{parameter.title}</td>
            <td className="text-break">
              {summarized ? parameter.left_summary
                  : <span className="machine-data">{value(parameter.left_value)}</span>}
            </td>
            <td className="text-break">
              {summarized ? parameter.right_summary
                  : <span className="machine-data">{value(parameter.right_value)}</span>}
            </td>
            <td>{leftOutAt(parameter)}</td>
          </tr>
      )
    }

    return fields.map((field, i) => (
        <tr key={parameter.parameter + field.name}>
          <td>{i === 0 ? parameter.title : null}</td>
          <td>{fieldTitle(field.name)}</td>
          <td className="text-break">{value(field.left)}</td>
          <td className="text-break">{value(field.right)}</td>
          <td>{i === 0 ? leftOutAt(parameter) : null}</td>
        </tr>
    ))
  }

  return (
      <React.Fragment>
        <table className="table table-sm mb-0">
          <thead>
          <tr>
            <th>Parameter</th>
            {withFields ? <th>Field</th> : null}
            <th>{leftTitle}</th>
            <th>{rightTitle}</th>
            <th>Left Out At Resolution</th>
          </tr>
          </thead>
          <tbody>
          {differing.map(rows)}
          </tbody>
        </table>

        <p className="mt-3 mb-0">
          {matching.length === 0 ? "The two are different fingerprints at every resolution." : null}
          {matching.length === 1 ? "The two are the same fingerprint at the " + matching[0] + " resolution." : null}
          {matching.length > 1 ? "The two are the same fingerprint at the "
              + matching.slice(0, -1).join(", ") + " and " + matching[matching.length - 1] + " resolutions." : null}
        </p>
      </React.Fragment>
  )

}
