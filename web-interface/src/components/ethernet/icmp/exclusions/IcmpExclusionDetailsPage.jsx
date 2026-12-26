import React, {useContext, useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import {toast} from "react-toastify";
import ApiRoutes from "../../../../util/ApiRoutes";
import usePageTitle from "../../../../util/UsePageTitle";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import LoadingSpinner from "../../../misc/LoadingSpinner";
import CardTitleWithControls from "../../../shared/CardTitleWithControls";
import PageActions, {PageAction} from "../../../shared/PageActions";
import PivotsDrawer from "../../../shared/PivotsDrawer";
import {addressPivot, macPivot, pivotGroups} from "../../../shared/exclusions/ExclusionPivots";
import IcmpService from "../../../../services/ethernet/IcmpService";
import {UserContext} from "../../../../App";
import {userHasPermission} from "../../../../util/Tools";

const icmpService = new IcmpService();

const typeName = (t) => t === "REDIRECT" ? "Redirect" : t === "TRACEROUTE" ? "Traceroute" : t === "TUNNEL" ? "Tunnel" : t;

export default function IcmpExclusionDetailsPage() {

  const {uuid} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const canEdit = userHasPermission(user, "ethernet_monitoring_manage");

  const [exclusion, setExclusion] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [redirect, setRedirect] = useState(false);
  const [revision, setRevision] = useState(new Date());

  usePageTitle(exclusion ? `ICMP Exclusion: ${exclusion.name}` : "ICMP Exclusion Details");

  useEffect(() => {
    setExclusion(null);
    icmpService.findExclusion(uuid, organizationId, tenantId, setExclusion, () => setNotFound(true));
  }, [uuid, organizationId, tenantId, revision]);

  const onToggleEnabled = (e) => {
    e.preventDefault();

    if (exclusion.enabled && !confirm("Really disable this exclusion? " +
        "Suppressed detections are detected again with the next detection run.")) {
      return;
    }
    icmpService.setExclusionEnabled(uuid, organizationId, tenantId, !exclusion.enabled, () => {
      toast.success(exclusion.enabled ? "Exclusion disabled." : "Exclusion enabled.");
      setRevision(new Date());
    });
  }

  const onApply = (e) => {
    e.preventDefault();

    const matching = exclusion.matching_detections;
    if (!confirm("Delete the " + numeral(matching).format("0,0") + " existing " +
        (matching === 1 ? "detection" : "detections") + " matching this exclusion now? This cannot be undone.")) {
      return;
    }

    icmpService.applyExclusion(uuid, organizationId, tenantId, (response) => {
      toast.success("Deleted " + numeral(response.data.deleted).format("0,0") +
          (response.data.deleted === 1 ? " detection." : " detections."));
      setRevision(new Date());
    });
  }

  const onDelete = (e) => {
    e.preventDefault();
    if (!confirm("Really delete this exclusion? Suppressed detections are detected again with the next detection run.")) {
      return;
    }
    icmpService.deleteExclusion(uuid, organizationId, tenantId, () => {
      toast.success("Exclusion deleted.");
      setRedirect(true);
    });
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.ETHERNET.ICMP.EXCLUSIONS.INDEX} />
  }

  if (notFound) {
    return (
      <div className="alert alert-warning">
        Exclusion not found. <Link to={ApiRoutes.ETHERNET.ICMP.EXCLUSIONS.INDEX}>Back to Exclusions</Link>
      </div>
    )
  }

  if (!exclusion) {
    return <LoadingSpinner />
  }

  const criterion = (label, value) => {
    if (!value) {
      return null;
    }

    return (
      <React.Fragment>
        <dt>{label}</dt>
        <dd className="machine-data">{value}</dd>
      </React.Fragment>
    )
  }

  const routes = ApiRoutes.ETHERNET.ICMP;
  const ofType = (type, links) => !exclusion.detection_types || exclusion.detection_types.includes(type) ? links : [];

  const pivots = pivotGroups([
    {
      title: "Redirects",
      links: ofType("REDIRECT", [
        addressPivot("Redirects From This Sender Address", routes.REDIRECTS.INDEX, "sender_address", exclusion.source_cidr),
        macPivot("Redirects From This Sender MAC", routes.REDIRECTS.INDEX, "sender_mac", exclusion.source_mac),
        addressPivot("Redirects to This Advertised Gateway", routes.REDIRECTS.INDEX, "gateway_address", exclusion.gateway_cidr)
      ])
    },
    {
      title: "Traceroutes",
      links: ofType("TRACEROUTE", exclusion.gateway_cidr ? [] : [
        addressPivot("Traceroutes From This Address", routes.TRACEROUTES.INDEX, "source_address", exclusion.source_cidr),
        macPivot("Traceroutes From This MAC", routes.TRACEROUTES.INDEX, "source_mac", exclusion.source_mac)
      ])
    },
    {
      title: "Tunnels",
      links: ofType("TUNNEL", exclusion.gateway_cidr ? [] : [
        addressPivot("Tunnels From This Address", routes.TUNNELS.INDEX, "source_address", exclusion.source_cidr),
        macPivot("Tunnels From This MAC", routes.TUNNELS.INDEX, "source_mac", exclusion.source_mac)
      ])
    }
  ]);

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-12">
          <nav aria-label="breadcrumb">
            <ol className="breadcrumb">
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.OVERVIEW}>Ethernet</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.ICMP.OVERVIEW}>ICMP</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.ICMP.EXCLUSIONS.INDEX}>Exclusions</Link></li>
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
          <PageActions back={ApiRoutes.ETHERNET.ICMP.EXCLUSIONS.INDEX}>
            {canEdit ?
              <React.Fragment>
                <PageAction to={ApiRoutes.ETHERNET.ICMP.EXCLUSIONS.EDIT(exclusion.uuid)}>Edit</PageAction>
                <PageAction onClick={onToggleEnabled}>
                  {exclusion.enabled ? "Disable Exclusion" : "Enable Exclusion"}
                </PageAction>
                <PageAction onClick={onApply} danger={true} disabled={!exclusion.matching_detections}>
                  Delete Matching Detections
                </PageAction>
                <PageAction onClick={onDelete} danger={true}>Delete Exclusion</PageAction>
              </React.Fragment>
              : null}
          </PageActions>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-6">
          <div className="card">
            <div className="card-body">
              <CardTitleWithControls title="Details" refreshAction={() => setRevision(new Date())} />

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
                  {exclusion.enabled ? null :
                    <span className="text-muted"> (kept, but not applied until enabled again)</span>}
                </dd>
                <dt>Last Matched</dt>
                <dd>
                  {exclusion.last_matched_at ?
                    <span title={moment(exclusion.last_matched_at).format()}>
                      {moment(exclusion.last_matched_at).fromNow()}
                    </span>
                    : <span className="text-muted">Never</span>}
                </dd>
                <dt>Suppressed Detections</dt>
                <dd>{numeral(exclusion.match_count).format("0,0")}</dd>
                <dt>Matching Existing Detections</dt>
                <dd>
                  {exclusion.matching_detections === null || exclusion.matching_detections === undefined
                    ? <span className="text-muted">n/a</span>
                    : numeral(exclusion.matching_detections).format("0,0")}
                </dd>
                <dt>Created</dt>
                <dd title={moment(exclusion.created_at).format()}>{moment(exclusion.created_at).fromNow()}</dd>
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
              <CardTitleWithControls title="Exclusion Criteria" />

              <p className="text-muted">A detection is suppressed when all of these match.</p>

              <dl className="mb-0">
                {criterion("Detection Types", exclusion.detection_types ? exclusion.detection_types.map(typeName).join(", ") : null)}
                {criterion("Source Address", exclusion.source_cidr)}
                {criterion("Source MAC", exclusion.source_mac)}
                {criterion("Advertised Gateway", exclusion.gateway_cidr)}
              </dl>
            </div>
          </div>
        </div>
      </div>

      {pivots.length > 0 ?
        <PivotsDrawer groups={pivots} title="Pivot: detections pre-filtered to the criteria of this exclusion" />
        : null}
    </React.Fragment>
  )

}
