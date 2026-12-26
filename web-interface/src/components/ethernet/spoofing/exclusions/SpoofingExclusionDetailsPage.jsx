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
import SpoofingService from "../../../../services/ethernet/SpoofingService";
import {UserContext} from "../../../../App";
import {userHasPermission} from "../../../../util/Tools";
import {spoofingTypeToName} from "../SpoofingType";

const spoofingService = new SpoofingService();

export default function SpoofingExclusionDetailsPage() {

  const {uuid} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();
  const user = useContext(UserContext);
  const canEdit = userHasPermission(user, "ethernet_monitoring_manage");

  const [exclusion, setExclusion] = useState(null);
  const [notFound, setNotFound] = useState(false);
  const [redirect, setRedirect] = useState(false);
  const [revision, setRevision] = useState(new Date());

  usePageTitle(exclusion ? `Spoofing Exclusion: ${exclusion.name}` : "Spoofing Exclusion Details");

  useEffect(() => {
    setExclusion(null);
    spoofingService.findExclusion(uuid, organizationId, tenantId, setExclusion, () => setNotFound(true));
  }, [uuid, organizationId, tenantId, revision]);

  const onToggleEnabled = (e) => {
    e.preventDefault();

    if (exclusion.enabled && !confirm("Really disable this exclusion? " +
        "Findings it matched are detected again with the next detection run.")) {
      return;
    }

    spoofingService.setExclusionEnabled(uuid, organizationId, tenantId, !exclusion.enabled, () => {
      toast.success(exclusion.enabled ? "Exclusion disabled." : "Exclusion enabled.");
      setRevision(new Date());
    });
  }

  const onApply = (e) => {
    e.preventDefault();

    const impact = exclusion.impact;
    if (!confirm("Delete the " + numeral(impact.matching_findings).format("0,0") + " existing " +
        (impact.matching_findings === 1 ? "finding" : "findings") + " matching this exclusion now? This cannot be undone.")) {
      return;
    }

    spoofingService.applyExclusion(uuid, organizationId, tenantId, (response) => {
      toast.success("Deleted " + numeral(response.data.matching_findings).format("0,0") +
          (response.data.matching_findings === 1 ? " finding." : " findings."));
      setRevision(new Date());
    });
  }

  const onDelete = (e) => {
    e.preventDefault();

    if (!confirm("Really delete this exclusion? Findings it matched are detected again with the next detection run. " +
        "Findings that were deleted with it are not restored.")) {
      return;
    }

    spoofingService.deleteExclusion(uuid, organizationId, tenantId, () => {
      toast.success("Exclusion deleted.");
      setRedirect(true);
    });
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.ETHERNET.SPOOFING.EXCLUSIONS.INDEX} />
  }

  if (notFound) {
    return (
      <div className="alert alert-warning">
        Exclusion not found. <Link to={ApiRoutes.ETHERNET.SPOOFING.EXCLUSIONS.INDEX}>Back to Exclusions</Link>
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

  const hasMatches = exclusion.impact && exclusion.impact.matching_findings > 0;

  const routes = ApiRoutes.ETHERNET.SPOOFING;
  const ofType = (type, links) => !exclusion.types || exclusion.types.includes(type) ? links : [];

  const pivots = pivotGroups([
    {
      title: spoofingTypeToName("ARP"),
      links: ofType("ARP", [
        addressPivot("Findings for This Claimed Address", routes.ARP.INDEX, "address", exclusion.address_cidr),
        macPivot("Findings of This Spoofer MAC", routes.ARP.INDEX, "spoofer_mac", exclusion.mac)
      ])
    },
    {
      title: spoofingTypeToName("DHCP"),
      links: ofType("DHCP", [
        addressPivot("Findings of This Server Address", routes.DHCP.INDEX, "server_address", exclusion.address_cidr),
        macPivot("Findings of This Server MAC", routes.DHCP.INDEX, "server_mac", exclusion.mac)
      ])
    },
    {
      title: spoofingTypeToName("NAME_RESOLUTION"),
      links: ofType("NAME_RESOLUTION", [
        macPivot("Findings of This Responder MAC", routes.NAME_RESOLUTION.INDEX, "responder_mac", exclusion.mac)
      ])
    },
    {
      title: spoofingTypeToName("DNS"),
      links: ofType("DNS", [
        addressPivot("Findings for This Resolver Address", routes.DNS.INDEX, "server_address", exclusion.address_cidr),
        macPivot("Findings of This Spoofer MAC", routes.DNS.INDEX, "spoofer_mac", exclusion.mac)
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
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.SPOOFING.ARP.INDEX}>Spoofing</Link></li>
              <li className="breadcrumb-item"><Link to={ApiRoutes.ETHERNET.SPOOFING.EXCLUSIONS.INDEX}>Exclusions</Link></li>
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
          <PageActions back={ApiRoutes.ETHERNET.SPOOFING.EXCLUSIONS.INDEX}>
            {canEdit ?
              <React.Fragment>
                <PageAction to={ApiRoutes.ETHERNET.SPOOFING.EXCLUSIONS.EDIT(exclusion.uuid)}>Edit</PageAction>
                <PageAction onClick={onToggleEnabled}>
                  {exclusion.enabled ? "Disable Exclusion" : "Enable Exclusion"}
                </PageAction>
                <PageAction onClick={onApply} danger={true} disabled={!hasMatches}>
                  Delete Matching Findings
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
                <dt>Suppressed Findings</dt>
                <dd title="Findings that were kept out of detection, counted once per detection run">
                  {numeral(exclusion.match_count).format("0,0")}
                </dd>
                <dt>Matching Existing Findings</dt>
                <dd>
                  {exclusion.impact ? numeral(exclusion.impact.matching_findings).format("0,0") : <span className="text-muted">n/a</span>}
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

              <p className="text-muted">
                A finding is excluded when all of these match.
              </p>

              <dl className="mb-0">
                {criterion("Types", exclusion.types ? exclusion.types.map(spoofingTypeToName).join(", ") : null)}
                {criterion("Claimed Address", exclusion.address_cidr)}
                {criterion("Device MAC", exclusion.mac)}
              </dl>
            </div>
          </div>
        </div>
      </div>

      {pivots.length > 0 ?
        <PivotsDrawer groups={pivots} title="Pivot: findings pre-filtered to the criteria of this exclusion" />
        : null}
    </React.Fragment>
  )

}
