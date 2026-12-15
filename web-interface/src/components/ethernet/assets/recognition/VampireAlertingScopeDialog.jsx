import React, {useEffect, useState} from "react";
import {Link} from "react-router-dom";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import DeviceRecognitionService from "../../../../services/ethernet/DeviceRecognitionService";
import SegmentationService from "../../../../services/ethernet/SegmentationService";
import ApiRoutes from "../../../../util/ApiRoutes";
import {apiErrorMessage} from "../../../../util/Tools";

const deviceRecognitionService = new DeviceRecognitionService();
const segmentationService = new SegmentationService();

export default function VampireAlertingScopeDialog({organizationId, tenantId, category = false, target, alerting,
                                                    onClose, onComplete}) {

  // A vampire that follows its category shows the scope of the category, and saving gives it a setting of its own.
  const [scope, setScope] = useState(alerting.scope === "SEGMENTS" ? "SEGMENTS" : "ALL");
  const [selected, setSelected] = useState(alerting.scope === "SEGMENTS" ? alerting.segments.map((s) => s.uuid) : []);

  const [segments, setSegments] = useState(null);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [errorMessage, setErrorMessage] = useState(null);

  const deletedSegments = alerting.scope === "SEGMENTS" && alerting.segments.some((s) => !s.name);

  useEffect(() => {
    let current = true;

    segmentationService.findSelectorOptions(organizationId, tenantId, (options) => {
      if (current) {
        setSegments(options.segments);
        // A deleted segment cannot be saved again.
        setSelected((uuids) => uuids.filter((uuid) => options.segments.some((s) => s.uuid === uuid)));
      }
    });

    return () => { current = false; }
  }, [organizationId, tenantId]);

  const toggleSegment = (uuid) => {
    setSelected(selected.includes(uuid) ? selected.filter((s) => s !== uuid) : [...selected, uuid]);
  }

  const inSegments = scope === "SEGMENTS";

  const formIsReady = () => {
    return !isSubmitting && (!inSegments || (segments !== null && selected.length > 0));
  }

  const onSubmit = (e) => {
    e.preventDefault();

    if (!formIsReady()) {
      return;
    }

    setIsSubmitting(true);
    setErrorMessage(null);

    const request = {
      enabled: true,
      scope: inSegments ? "SEGMENTS" : "ALL",
      segments: inSegments ? selected : []
    };

    const onError = (error) => {
      setIsSubmitting(false);
      setErrorMessage(apiErrorMessage(error, "Could not save the scope."));
    }

    if (category) {
      deviceRecognitionService.setCategoryAlerting(target.id, organizationId, tenantId, request, onComplete, onError);
    } else {
      deviceRecognitionService.setDefinitionAlerting(target.id, organizationId, tenantId, request, onComplete, onError);
    }
  }

  const scopeChoice = (value, title) => {
    return (
      <div className="form-check">
        <input className="form-check-input" type="radio" name="vampire-alerting-scope"
               id={"vampire-alerting-scope-" + value}
               checked={scope === value} onChange={() => setScope(value)} />
        <label className="form-check-label" htmlFor={"vampire-alerting-scope-" + value}>{title}</label>
      </div>
    )
  }

  const segmentChoices = () => {
    if (!segments) {
      return <LoadingSpinner />
    }

    // Assets are part of segments of the own network. Other kinds are only listed if they are selected already.
    const choices = segments.filter((s) => s.kind === "INTERNAL" || selected.includes(s.uuid));

    if (choices.length === 0) {
      return (
        <div className="text-muted">
          No segments are defined yet.{' '}
          <Link to={ApiRoutes.ETHERNET.SEGMENTATION.SEGMENTS.INDEX} target="_blank" rel="noreferrer">Create one</Link> first.
        </div>
      )
    }

    return choices.map((segment) => {
      return (
        <div className="form-check" key={segment.uuid}>
          <input className="form-check-input" type="checkbox" id={"vampire-alerting-segment-" + segment.uuid}
                 checked={selected.includes(segment.uuid)} onChange={() => toggleSegment(segment.uuid)} />
          <label className="form-check-label" htmlFor={"vampire-alerting-segment-" + segment.uuid}>
            {segment.name}
          </label>
        </div>
      )
    });
  }

  return (
    <React.Fragment>
      <div className="modal-backdrop fade show"></div>
      <div className="modal fade show" style={{display: "block"}}>
        <div className="modal-dialog modal-lg modal-dialog-centered modal-dialog-scrollable">
          <form className="modal-content" onSubmit={onSubmit}>
            <div className="modal-header">
              <h1 className="modal-title fs-5">Edit Alerting Scope</h1>
              <button type="button" className="btn-close" onClick={onClose}></button>
            </div>
            <div className="modal-body">
              <dl>
                <dt>{category ? "Category" : "Vampire"}</dt>
                <dd>{target.name}</dd>
              </dl>

              <div className="mb-3">
                <label className="form-label">Alert on Recognized Assets</label>
                {scopeChoice("ALL", "Everywhere")}
                {scopeChoice("SEGMENTS", "In selected segments")}
              </div>

              {inSegments ?
                <div className="mb-3">
                  <label className="form-label">Segments</label>
                  {segmentChoices()}
                  <div className="form-text">
                    An alert is raised when the asset is part of at least one of the selected segments.
                    {deletedSegments ? " A segment of the current setting was deleted and is removed when you save." : null}
                  </div>
                </div> : null}

              {!category && alerting.inherited ?
                <p className="text-muted">
                  This vampire follows its category. Saving gives it a setting of its own.
                </p> : null}

              {errorMessage ? <div className="alert alert-danger mb-0">{errorMessage}</div> : null}
            </div>
            <div className="modal-footer">
              <button type="button" className="btn btn-secondary" onClick={onClose} disabled={isSubmitting}>Close</button>
              <button type="submit" className="btn btn-primary" disabled={!formIsReady()}>
                {isSubmitting ? <span><i className="fa-solid fa-circle-notch fa-spin"></i> &nbsp;Saving ...</span>
                  : "Save Scope"}
              </button>
            </div>
          </form>
        </div>
      </div>
    </React.Fragment>
  )

}
