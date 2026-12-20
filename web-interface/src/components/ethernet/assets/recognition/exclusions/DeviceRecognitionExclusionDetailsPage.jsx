import React, {useContext, useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import {toast} from "react-toastify";
import ApiRoutes from "../../../../../util/ApiRoutes";
import usePageTitle from "../../../../../util/UsePageTitle";
import useSelectedTenant from "../../../../system/tenantselector/useSelectedTenant";
import LoadingSpinner from "../../../../misc/LoadingSpinner";
import CardTitleWithControls from "../../../../shared/CardTitleWithControls";
import PageActions, {PageAction} from "../../../../shared/PageActions";
import DeviceDefinitionLink from "../DeviceDefinitionLink";
import DeviceRecognitionService from "../../../../../services/ethernet/DeviceRecognitionService";
import {UserContext} from "../../../../../App";
import {userHasPermission} from "../../../../../util/Tools";
import DeviceRecognitionExclusionImpact from "./DeviceRecognitionExclusionImpact";
import {effectExplanation, effectTitle} from "./DeviceRecognitionExclusionForm";

const deviceRecognitionService = new DeviceRecognitionService();

export default function DeviceRecognitionExclusionDetailsPage() {

  const {uuid} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const canEdit = userHasPermission(user, "ethernet_assets_manage");

  const [exclusion, setExclusion] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [redirect, setRedirect] = useState(false);
  const [revision, setRevision] = useState(new Date());

  usePageTitle(exclusion ? `Device Recognition Exclusion: ${exclusion.name}` : "Device Recognition Exclusion Details");

  useEffect(() => {
    let current = true;

    setExclusion(null);
    setNotFound(false);
    deviceRecognitionService.findExclusion(uuid, organizationId, tenantId, (found) => {
      if (current) {
        setExclusion(found);
      }
    }, () => {
      if (current) {
        setNotFound(true);
      }
    });

    return () => { current = false; };
  }, [uuid, organizationId, tenantId, revision]);

  const onToggleEnabled = (e) => {
    e.preventDefault();

    deviceRecognitionService.setExclusionEnabled(uuid, organizationId, tenantId, !exclusion.enabled, () => {
      toast.success(exclusion.enabled ? "Exclusion disabled." : "Exclusion enabled.");
      setRevision(new Date());
    });
  }

  const onDelete = (e) => {
    e.preventDefault();

    if (!confirm("Really delete this exclusion? The assets it covers are recognized and can raise alerts again.")) {
      return;
    }

    deviceRecognitionService.deleteExclusion(uuid, organizationId, tenantId, () => {
      toast.success("Exclusion deleted.");
      setRedirect(true);
    });
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.INDEX} />
  }

  if (notFound) {
    return (
      <div className="alert alert-warning">
        Exclusion not found. <Link to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.INDEX}>Back to Exclusions</Link>
      </div>
    )
  }

  if (!exclusion) {
    return <LoadingSpinner />
  }

  const definitions = exclusion.definitions ? exclusion.definitions : [];
  const categories = exclusion.categories ? exclusion.categories : [];
  const everyDevice = definitions.length === 0 && categories.length === 0;

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-12">
          <nav aria-label="breadcrumb">
            <ol className="breadcrumb">
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.OVERVIEW}>Ethernet</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.ASSETS.INDEX}>Assets</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.INDEX}>Device Recognition Exclusions</Link></li>
              <li className="breadcrumb-item active" aria-current="page">{exclusion.name}</li>
            </ol>
          </nav>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-6">
          <h1>Exclusion &quot;{exclusion.name}&quot;</h1>
        </div>

        <div className="col-6 text-end">
          <PageActions back={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.INDEX}>
            {canEdit ?
              <PageAction to={ApiRoutes.ETHERNET.ASSETS.RECOGNITION.EXCLUSIONS.EDIT(exclusion.uuid)}>Edit</PageAction>
              : null}
          </PageActions>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-6">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Details" />

              <dl className="mb-0">
                <dt>Name</dt>
                <dd>{exclusion.name}</dd>
                <dt>Description</dt>
                <dd>
                  {exclusion.description ?
                    <span style={{whiteSpace: "pre-wrap"}}>{exclusion.description}</span>
                    : <span className="text-muted">No description.</span>}
                </dd>
                <dt>Status</dt>
                <dd>
                  {exclusion.enabled ? "Enabled" : <span className="text-warning">Disabled</span>}
                </dd>
                <dt>Effect</dt>
                <dd>
                  {effectTitle(exclusion.effect)}
                  <div className="text-muted">{effectExplanation(exclusion.effect)}</div>
                </dd>
                <dt>Last Matched</dt>
                <dd>
                  {exclusion.last_matched_at ?
                    <span title={moment(exclusion.last_matched_at).format()}>
                      {moment(exclusion.last_matched_at).fromNow()}
                    </span>
                    : <span className="text-muted">Never</span>}
                </dd>
                <dt>Times Applied</dt>
                <dd title={exclusion.effect === "ALERT"
                  ? "Alerts that were not raised because of this exclusion"
                  : "Recognitions that were prevented by this exclusion"}>
                  {numeral(exclusion.match_count).format("0,0")}
                </dd>
                <dt>Created</dt>
                <dd title={moment(exclusion.created_at).format()}>
                  {moment(exclusion.created_at).fromNow()}
                  {exclusion.created_by_name ? <span className="text-muted"> by {exclusion.created_by_name}</span> : null}
                </dd>
                <dt>Last Updated</dt>
                <dd className="mb-0" title={moment(exclusion.updated_at).format()}>
                  {moment(exclusion.updated_at).fromNow()}
                </dd>
              </dl>
            </div>
          </div>
        </div>

        <div className="col-6">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Criteria" />

              <p className="text-muted">
                The exclusion covers an asset when all of these match.
              </p>

              <dl className="mb-0">
                {exclusion.mac ?
                  <React.Fragment>
                    <dt>{exclusion.mac_is_prefix ? "Vendor Prefix" : "MAC Address"}</dt>
                    <dd className="machine-data">{exclusion.mac}</dd>
                  </React.Fragment> : null}
                {exclusion.address_cidr ?
                  <React.Fragment>
                    <dt>Network</dt>
                    <dd className="machine-data">{exclusion.address_cidr}</dd>
                  </React.Fragment> : null}
                {exclusion.segment ?
                  <React.Fragment>
                    <dt>Segment</dt>
                    <dd>
                      {exclusion.segment.name ?
                        <Link to={ApiRoutes.ETHERNET.SEGMENTATION.SEGMENTS.DETAILS(exclusion.segment.uuid)}>
                          {exclusion.segment.name}
                        </Link>
                        : <span className="text-warning">The segment was deleted. The exclusion covers no asset.</span>}
                    </dd>
                  </React.Fragment> : null}
              </dl>
            </div>
          </div>

          <div className="card mt-3">
            <div className="card-body">
              <CardTitleWithControls title="Devices" />

              {everyDevice ?
                <p className="text-muted mb-0">
                  The exclusion is not limited to certain devices and covers every device.
                </p>
                : <React.Fragment>
                  <p className="text-muted">
                    The exclusion is limited to the devices listed here. A definition includes the definitions
                    below it.
                  </p>

                  <dl className="mb-0">
                    {definitions.length > 0 ?
                      <React.Fragment>
                        <dt>Definitions</dt>
                        <dd className={categories.length > 0 ? null : "mb-0"}>
                          {definitions.map((d, i) => {
                            return (
                              <React.Fragment key={d.id}>
                                {i > 0 ? ", " : null}
                                <DeviceDefinitionLink id={d.id} name={d.name} linked={!!d.name} />
                              </React.Fragment>
                            )
                          })}
                        </dd>
                      </React.Fragment> : null}
                    {categories.length > 0 ?
                      <React.Fragment>
                        <dt>Categories</dt>
                        <dd className="mb-0">
                          {categories.map((c, i) => {
                            return (
                              <React.Fragment key={c.id}>
                                {i > 0 ? ", " : null}
                                {c.name ? c.name : <span className="machine-data">{c.id}</span>}
                              </React.Fragment>
                            )
                          })}
                        </dd>
                      </React.Fragment> : null}
                  </dl>
                </React.Fragment>}
            </div>
          </div>

          {canEdit ?
            <div className="row mt-3">
              <div className="col-6">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title={exclusion.enabled ? "Disable Exclusion" : "Enable Exclusion"} slim={true} />

                    <p>
                      {exclusion.enabled ?
                        "A disabled exclusion is kept but no longer applied. The assets it covers are recognized " +
                        "and can raise alerts again."
                        : "Enable the exclusion to apply it again with the next recognition run."}
                    </p>

                    <button className={"btn btn-sm " + (exclusion.enabled ? "btn-warning" : "btn-success")}
                            onClick={onToggleEnabled}>
                      {exclusion.enabled ? "Disable Exclusion" : "Enable Exclusion"}
                    </button>
                  </div>
                </div>
              </div>

              <div className="col-6">
                <div className="card">
                  <div className="card-body">
                    <CardTitleWithControls title="Delete Exclusion" slim={true} />

                    <p>
                      The assets this exclusion covers are recognized and can raise alerts again after it is deleted.
                    </p>

                    <button className="btn btn-sm btn-danger" onClick={onDelete}>Delete Exclusion</button>
                  </div>
                </div>
              </div>
            </div> : null}
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-12">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Covered Assets"
                                     refreshAction={() => setRevision(new Date())} />

              <p className="text-muted">
                Known assets this exclusion currently covers. Assets discovered later that match the criteria are
                covered as well.
              </p>

              {exclusion.impact ?
                <DeviceRecognitionExclusionImpact impact={exclusion.impact} />
                : <div className="alert alert-warning mb-0">
                  The criteria of this exclusion are not valid, so the covered assets cannot be determined.
                </div>}
            </div>
          </div>
        </div>
      </div>
    </React.Fragment>
  )

}
