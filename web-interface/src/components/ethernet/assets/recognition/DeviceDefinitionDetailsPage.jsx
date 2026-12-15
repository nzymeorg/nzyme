import React, {useEffect, useState} from "react";
import {Link, useParams} from "react-router-dom";
import ApiRoutes from "../../../../util/ApiRoutes";
import usePageTitle from "../../../../util/UsePageTitle";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import DeviceRecognitionService from "../../../../services/ethernet/DeviceRecognitionService";
import {formatCount} from "../details/AssetProfileHelpers";
import {matchTitle} from "./DeviceDefinitionHelpers";
import {DefinitionRecognitionSwitch} from "./RecognitionSwitch";
import RecognizedAssetsLink from "./RecognizedAssetsLink";

const deviceRecognitionService = new DeviceRecognitionService();

const definitionLinks = (references) => {
  return references.map((reference, i) => {
    return (
      <React.Fragment key={reference.id}>
        {i > 0 ? ", " : null}
        <Link to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.DEFINITION_DETAILS(reference.id)}>{reference.name}</Link>
      </React.Fragment>
    )
  });
}

export default function DeviceDefinitionDetailsPage() {

  const {id} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();

  const [details, setDetails] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [revision, setRevision] = useState(new Date());

  usePageTitle(details ? `Device Definition: ${details.definition.name}` : "Device Definition Details");

  useEffect(() => {
    let current = true;

    setDetails(null);
    setNotFound(false);
    deviceRecognitionService.findDefinition(id, organizationId, tenantId, (response) => {
      if (current) {
        setDetails(response);
      }
    }, () => {
      if (current) {
        setNotFound(true);
      }
    });

    return () => { current = false; }
  }, [id, organizationId, tenantId, revision]);

  const refresh = () => setRevision(new Date());

  if (notFound) {
    return (
      <div className="alert alert-warning">
        Device definition not found.{' '}
        <Link to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.DEFINITIONS}>Back to Device Definitions</Link>
      </div>
    )
  }

  if (!details) {
    return <LoadingSpinner />
  }

  const definition = details.definition;

  const indicators = () => {
    if (details.indicators.length === 0) {
      return <div className="alert alert-info mb-0">This definition has no indicators.</div>
    }

    return (
      <table className="table table-sm table-hover table-striped mb-0">
        <thead>
        <tr>
          <th>Looks At</th>
          <th>Comparison</th>
          <th>Values</th>
          <th>Weight</th>
          <th>Required</th>
          <th>Description</th>
        </tr>
        </thead>
        <tbody>
        {details.indicators.map((indicator) => {
          return (
            <tr key={indicator.id}>
              <td>{indicator.observable_title}</td>
              <td>{matchTitle(indicator.match)}</td>
              <td>
                {indicator.values.map((value, i) => {
                  return <div key={i} className="text-break"><span className="machine-data">{value}</span></div>
                })}
              </td>
              <td>{formatCount(indicator.weight)}</td>
              <td>{indicator.required ? "Yes" : "No"}</td>
              <td>{indicator.description ? indicator.description : <span className="text-muted">None</span>}</td>
            </tr>
          )
        })}
        </tbody>
      </table>
    )
  }

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-12">
          <nav aria-label="breadcrumb">
            <ol className="breadcrumb">
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.OVERVIEW}>Ethernet</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.ASSETS.INDEX}>Assets</Link></li>
              <li className="breadcrumb-item">
                <Link to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.DEFINITIONS}>Device Definitions</Link>
              </li>
              <li className="breadcrumb-item active" aria-current="page">{definition.name}</li>
            </ol>
          </nav>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <h1>Device Definition &quot;{definition.name}&quot;</h1>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Definition" refreshAction={refresh} />

              <div className="row">
                <div className="col-md-6">
                  <dl className="mb-0">
                    <dt>Name</dt>
                    <dd>{definition.name}</dd>
                    <dt>Category</dt>
                    <dd>{definition.category.name}</dd>
                    <dt>Vendor</dt>
                    <dd>{definition.vendor ? definition.vendor : <span className="text-muted">None</span>}</dd>
                    <dt>Parent</dt>
                    <dd>
                      {definition.parent ? definitionLinks([definition.parent]) : <span className="text-muted">None</span>}
                    </dd>
                    <dt>Description</dt>
                    <dd className="mb-0">
                      {definition.description ?
                        <span style={{whiteSpace: "pre-wrap"}}>{definition.description}</span>
                        : <span className="text-muted">No description.</span>}
                    </dd>
                  </dl>
                </div>

                <div className="col-md-6">
                  <dl className="mb-0">
                    <dt>Vampire</dt>
                    <dd>{definition.vampire ? "Yes" : "No"}</dd>
                    {definition.vampire ?
                      <React.Fragment>
                        <dt>Reason</dt>
                        <dd>
                          {definition.vampire_reason ? definition.vampire_reason
                            : <span className="text-muted">None</span>}
                        </dd>
                      </React.Fragment> : null}
                    <dt>Recognized Assets</dt>
                    <dd>
                      <RecognizedAssetsLink count={definition.recognized_assets} field="device" value={definition.name} />
                    </dd>
                    <dt>Recognition</dt>
                    <dd className="mb-0">
                      <DefinitionRecognitionSwitch definition={definition}
                                                   organizationId={organizationId}
                                                   tenantId={tenantId}
                                                   onChanged={refresh} />
                    </dd>
                  </dl>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>

      {details.indicators_readable ?
      <div className="row mt-3">
        <div className="col-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Indicators" helpLink="https://go.nzyme.org/ethernet-device-recognition-how" />

              <p className="text-muted">
                An asset is recognized as this device when the weights of the matching indicators add up to at
                least {formatCount(details.threshold)}. Evidence older
                than {formatCount(details.evidence_window_days)} {details.evidence_window_days === 1 ? "day" : "days"} before
                the asset was last seen is not counted.
              </p>

              {indicators()}
            </div>
          </div>
        </div>
      </div> : null}

      {details.ancestors.length > 0 || details.children.length > 0 ?
        <div className="row mt-3">
          <div className="col-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Related Definitions" />

                <dl className="mb-0">
                  {details.ancestors.length > 0 ?
                    <React.Fragment>
                      <dt>More General Devices</dt>
                      <dd className={details.children.length > 0 ? undefined : "mb-0"}>
                        {definitionLinks(details.ancestors)}
                      </dd>
                    </React.Fragment> : null}
                  {details.children.length > 0 ?
                    <React.Fragment>
                      <dt>More Specific Devices</dt>
                      <dd className="mb-0">{definitionLinks(details.children)}</dd>
                    </React.Fragment> : null}
                </dl>
              </div>
            </div>
          </div>
        </div> : null}
    </React.Fragment>
  )

}
