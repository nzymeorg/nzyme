import React, {useContext, useEffect, useRef, useState} from "react";
import numeral from "numeral";
import Dot11Service from "../../../services/Dot11Service";
import {TapContext} from "../../../App";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import GenericWidgetLoadingSpinner from "../../widgets/GenericWidgetLoadingSpinner";
import {DEFAULT_LIMIT} from "../../widgets/LimitSelector";
import ThreeColumnHistogram from "../../widgets/histograms/ThreeColumnHistogram";
import {BSSID_FILTER_FIELDS} from "../bssids/BssidFilterFields";
import {FINGERPRINT_RESOLUTIONS, resolutionTitle} from "./FingerprintResolutions";

const dot11Service = new Dot11Service();

const count = (number) => numeral(number).format("0,0");

export default function BSSIDFingerprintDistribution({timeRange, filters, setFilters, resolution, setResolution, revision, onRefresh, onClose}) {

  const tapContext = useContext(TapContext);
  const selectedTaps = tapContext.taps;

  const [limit, setLimit] = useState(DEFAULT_LIMIT);
  const [orderColumn, setOrderColumn] = useState("value1");
  const [orderDirection, setOrderDirection] = useState("DESC");

  const [data, setData] = useState(null);
  const [error, setError] = useState(null);

  const card = useRef(null);

  useEffect(() => {
    const controller = new AbortController();

    setData(null);
    setError(null);
    dot11Service.findBSSIDFingerprintDistribution(timeRange, filters, resolution, orderColumn, orderDirection, limit,
        selectedTaps, (response) => { if (!controller.signal.aborted) setData(response) },
        (failure) => { if (!controller.signal.aborted) setError(failure) },
        controller.signal);

    return () => controller.abort();
  }, [selectedTaps, filters, timeRange, resolution, orderColumn, orderDirection, limit, revision]);

  useEffect(() => {
    if (card.current) {
      card.current.scrollIntoView({behavior: "smooth", block: "nearest"});
    }
  }, []);

  const selectResolution = (e, selected) => {
    e.preventDefault();
    setResolution(selected);
  }

  const close = (e) => {
    e.preventDefault();
    onClose();
  }

  const summary = () => {
    const counted = data.counted_access_points;
    const notCounted = data.access_points - counted;
    const ofOne = data.fingerprints_of_one_access_point;
    const several = data.access_points_with_several_fingerprints;

    return (
        <p className="mb-0">
          {count(counted)} {counted === 1 ? "access point has" : "access points have"} {count(data.fingerprints)} distinct{" "}
          {data.fingerprints === 1 ? "fingerprint" : "fingerprints"} at the {resolutionTitle(data.resolution)} resolution.{" "}
          {count(ofOne)} {ofOne === 1 ? "fingerprint belongs" : "fingerprints belong"} to a single access point.{" "}
          {count(several)} {several === 1 ? "access point has" : "access points have"} more than one fingerprint.
          {notCounted > 0 ?
              <React.Fragment>
                {" "}{count(notCounted)} matching {notCounted === 1 ? "access point is" : "access points are"} not
                counted, because no fingerprint is known for {notCounted === 1 ? "it" : "them"} at this resolution.
              </React.Fragment> : null}
        </p>
    )
  }

  const content = () => {
    if (error) {
      return (
          <div className="alert alert-warning mb-0 mt-3">
            {error.response && error.response.status === 422
                ? "The analysis took too long to build. Select a shorter time range or fewer taps."
                : "The analysis could not be loaded."}
          </div>
      )
    }

    if (!data) {
      return <GenericWidgetLoadingSpinner height={300} />
    }

    if (data.access_points === 0) {
      return <div className="alert alert-info mb-0 mt-3">No access points match the filters.</div>
    }

    return (
        <React.Fragment>
          {summary()}

          {data.fingerprints === 0 ? null :
              <ThreeColumnHistogram data={data.histogram}
                                    columnTitles={["Fingerprint", "Access Points", "SSIDs"]}
                                    columnFilterElements={[
                                      {field: "fingerprint_" + data.resolution.toLowerCase(), fields: BSSID_FILTER_FIELDS, setFilters: setFilters},
                                      null,
                                      null
                                    ]}
                                    customChartColumnValue={orderColumn === "value2" ? "column_three" : "column_two"}
                                    chartAxisTitle={orderColumn === "value2" ? "SSIDs" : "Access Points"}
                                    orderColumn={orderColumn}
                                    setOrderColumn={setOrderColumn}
                                    orderDirection={orderDirection}
                                    setOrderDirection={setOrderDirection}
                                    orderColumnOneIsKey={true}
                                    limit={limit}
                                    setLimit={setLimit} />}
        </React.Fragment>
    )
  }

  return (
      <div className="card" ref={card}>
        <div className="card-body">
          <CardTitleWithControls title="Fingerprint Analysis"
                                 refreshAction={onRefresh}
                                 fixedAppliedTimeRange={timeRange} />

          <div className="d-flex justify-content-between align-items-start mb-3">
            <div className="btn-group">
              <button className="btn btn-outline-secondary btn-sm dropdown-toggle" type="button" data-bs-toggle="dropdown">
                Resolution: {resolutionTitle(resolution)}
              </button>
              <ul className="dropdown-menu">
                {FINGERPRINT_RESOLUTIONS.map((r) => (
                    <li key={r.id}>
                      <a className="dropdown-item" href="#" onClick={(e) => selectResolution(e, r.id)}>{r.title}</a>
                    </li>
                ))}
              </ul>
            </div>

            <a href="#" onClick={close}>Close</a>
          </div>

          {content()}
        </div>
      </div>
  )

}
