import React, {useEffect, useState} from "react";
import {Link} from "react-router-dom";
import moment from "moment";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import DeviceRecognitionService from "../../../../services/ethernet/DeviceRecognitionService";
import ApiRoutes from "../../../../util/ApiRoutes";
import {formatCount, recognitionEndReasonTitle} from "./AssetProfileHelpers";
import DeviceDefinitionsUnavailableText from "../recognition/DeviceDefinitionsUnavailableText";
import DeviceDefinitionLink from "../recognition/DeviceDefinitionLink";
import AssetsFilterLink from "../recognition/AssetsFilterLink";

const deviceRecognitionService = new DeviceRecognitionService();

const time = (timestamp) => {
  if (!timestamp) {
    return <span className="text-muted">Unknown</span>
  }

  return <span title={moment(timestamp).format()}>{moment(timestamp).fromNow()}</span>
}

const definitionLink = (recognition, definitionsAvailable) => (
  <DeviceDefinitionLink id={recognition.definition.id}
                        name={recognition.definition.name}
                        linked={definitionsAvailable && recognition.end_reason !== "DEFINITION_REMOVED"} />
);

const weight = (value) => (value > 0 ? "+" : "") + formatCount(value);

function Evidence({recognition}) {
  return (
    <React.Fragment>
      <table className="table table-sm table-hover table-striped mb-1 mt-0">
        <thead>
        <tr>
          <th style={{width: "18%"}}>Indicator</th>
          <th style={{width: "30%"}}>Value</th>
          <th>Description</th>
          <th style={{width: "7%"}}>Weight</th>
          <th style={{width: "11%"}}>Last Seen</th>
        </tr>
        </thead>
        <tbody>
        {recognition.evidence.map((e, i) => {
          return (
            <tr key={i}>
              <td className="text-nowrap">{e.observable_title}</td>
              <td className="text-break"><span className="machine-data">{e.value}</span></td>
              <td>{e.description ? e.description : <span className="text-muted">None</span>}</td>
              <td>{weight(e.weight)}</td>
              <td className="text-nowrap">{e.last_seen ? time(e.last_seen) : <span className="text-muted">None</span>}</td>
            </tr>
          )
        })}
        </tbody>
      </table>

      <p className="text-muted mb-1">
        The weights add up to a score of {formatCount(recognition.score)}. The definition matches from a score
        of {formatCount(recognition.threshold)}.
      </p>
    </React.Fragment>
  )
}

export default function AssetRecognitionCard({asset, organizationId, tenantId, revision, onRefresh, canEdit}) {

  const [recognitions, setRecognitions] = useState(null);
  const [expanded, setExpanded] = useState([]);

  useEffect(() => {
    let current = true;

    setRecognitions(null);
    deviceRecognitionService.findRecognitionsOfAsset(asset.uuid, organizationId, tenantId, (response) => {
      if (current) {
        setRecognitions(response);
      }
    });

    return () => { current = false; }
  }, [asset.uuid, organizationId, tenantId, revision]);

  const title = <CardTitleWithControls title="Device Recognition"
                                       refreshAction={onRefresh}
                                       helpLink="https://go.nzyme.org/ethernet-device-recognition-reading" />;

  if (!recognitions) {
    return <React.Fragment>{title}<LoadingSpinner /></React.Fragment>
  }

  const excludeLink = (recognition) => {
    const parameters = new URLSearchParams({
      mac: asset.mac.address,
      definition_id: recognition.definition.id,
      effect: "RECOGNITION"
    });

    return ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.CREATE + "?" + parameters.toString();
  }

  const toggle = (e, recognition) => {
    e.preventDefault();

    setExpanded(expanded.includes(recognition.uuid)
      ? expanded.filter((uuid) => uuid !== recognition.uuid) : expanded.concat([recognition.uuid]));
  }

  const evidence = (recognition) => {
    if (recognition.evidence.length === 0) {
      return <span className="text-muted">None</span>
    }

    const shown = expanded.includes(recognition.uuid);

    return (
      <React.Fragment>
        {formatCount(recognition.evidence.length)} {recognition.evidence.length === 1 ? "indicator" : "indicators"}&nbsp;&nbsp;
        <a href="#" title={shown ? "Hide Evidence" : "Show Evidence"} onClick={(e) => toggle(e, recognition)}>
          <i className={"fa-solid " + (shown ? "fa-chevron-up" : "fa-chevron-down")}></i>
        </a>
      </React.Fragment>
    )
  }

  const currentRecognitions = () => {
    if (recognitions.recognitions.length === 0) {
      return (
        <div className="alert alert-info mb-0">
          This asset is not recognized as a known device.
          {!recognitions.available ? <React.Fragment>{" "}<DeviceDefinitionsUnavailableText /></React.Fragment>
            : (recognitions.evaluation_pending ? " It has not been evaluated yet." : null)}
        </div>
      )
    }

    return (
      <React.Fragment>
        {recognitions.recognitions.some((r) => r.conflicting) ?
          <p>
            The evidence matches several devices of the same category, so several devices may share this MAC address.
          </p> : null}

        <table className="table table-sm table-hover table-striped mb-0">
          <thead>
          <tr>
            <th>Device</th>
            <th>Category</th>
            <th>Vendor</th>
            <th>Vampire</th>
            <th>Score</th>
            <th>Recognized Since</th>
            <th>Evidence</th>
            {canEdit ? <th>Actions</th> : null}
          </tr>
          </thead>
          <tbody>
          {recognitions.recognitions.map((recognition) => {
            return (
              <React.Fragment key={recognition.uuid}>
                <tr>
                  <td>
                    {definitionLink(recognition, recognitions.available)}
                    <AssetsFilterLink field="device" value={recognition.definition.name}
                                      title="Show all assets that are recognized as this device" />
                  </td>
                  <td>
                    {recognition.category.name}
                    <AssetsFilterLink field="device_category" value={recognition.category.name}
                                      title="Show all assets that are recognized as a device of this category" />
                    {recognition.conflicting ? <span className="text-muted"> (several devices)</span> : null}
                  </td>
                  <td>
                    {recognition.vendor ?
                      <React.Fragment>
                        {recognition.vendor}
                        <AssetsFilterLink field="device_vendor" value={recognition.vendor}
                                          title="Show all assets that are recognized as a device of this vendor" />
                      </React.Fragment>
                      : <span className="text-muted">None</span>}
                  </td>
                  <td>{recognition.vampire ? "Yes" : "No"}</td>
                  <td>{formatCount(recognition.score)}</td>
                  <td>{time(recognition.first_recognized_at)}</td>
                  <td>{evidence(recognition)}</td>
                  {canEdit ? <td><Link to={excludeLink(recognition)}>Exclude</Link></td> : null}
                </tr>
                {recognition.evidence.length > 0 && expanded.includes(recognition.uuid) ?
                  <tr className="table-detail-row">
                    <td colSpan={canEdit ? 8 : 7} style={{paddingLeft: 20, paddingRight: 20}}>
                      <Evidence recognition={recognition} />
                    </td>
                  </tr> : null}
              </React.Fragment>
            )
          })}
          </tbody>
        </table>
      </React.Fragment>
    )
  }

  const ended = () => {
    if (recognitions.ended.length === 0) {
      return null;
    }

    return (
      <React.Fragment>
        <h6 className="mt-3">Previously Recognized</h6>

        <table className="table table-sm table-hover table-striped mb-0">
          <thead>
          <tr>
            <th>Device</th>
            <th>From</th>
            <th>Until</th>
            <th>Reason</th>
          </tr>
          </thead>
          <tbody>
          {recognitions.ended.map((recognition) => {
            return (
              <tr key={recognition.uuid}>
                <td>{definitionLink(recognition, recognitions.available)}</td>
                <td>{time(recognition.first_recognized_at)}</td>
                <td>{time(recognition.ended_at)}</td>
                <td>{recognitionEndReasonTitle(recognition.end_reason)}</td>
              </tr>
            )
          })}
          </tbody>
        </table>

        {recognitions.ended.length >= recognitions.max_ended ?
          <p className="text-muted mt-2 mb-0">
            The {formatCount(recognitions.max_ended)} most recently ended recognitions are listed.
          </p> : null}
      </React.Fragment>
    )
  }

  return (
    <React.Fragment>
      {title}
      {recognitions.forwards_traffic ?
        <p className="text-muted">
          This asset forwards traffic of other devices. Evidence from that traffic is not counted.
        </p> : null}
      {currentRecognitions()}
      {ended()}
    </React.Fragment>
  )

}
