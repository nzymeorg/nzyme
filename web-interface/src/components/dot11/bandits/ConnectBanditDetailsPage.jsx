import React, {useEffect, useState} from "react";
import {Link, useParams} from "react-router-dom";
import moment from "moment";
import {toast} from "react-toastify";
import ApiRoutes from "../../../util/ApiRoutes";
import Dot11Service from "../../../services/Dot11Service";
import LoadingSpinner from "../../misc/LoadingSpinner";
import usePageTitle from "../../../util/UsePageTitle";
import useSelectedTenant from "../../system/tenantselector/useSelectedTenant";
import PageActions, {PageAction} from "../../shared/PageActions";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import PivotLink from "../../shared/PivotLink";
import {Presets} from "../../shared/timerange/TimeRange";
import {BANDITS_HELP_LINKS, banditDetectionsLink, createBanditExclusionLink} from "./BanditLinks";
import {connectLevelToName} from "../../../util/ConnectLevels";

const dot11Service = new Dot11Service();

const SOURCE = "CONNECT";

export default function ConnectBanditDetailsPage() {

  const {id} = useParams();
  const [organizationId, tenantId] = useSelectedTenant();

  const [bandit, setBandit] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [toggling, setToggling] = useState(false);
  const [revision, setRevision] = useState(new Date());

  usePageTitle(bandit ? `Bandit: ${bandit.name}` : "Bandit Details");

  useEffect(() => setBandit(null), [id, organizationId, tenantId]);

  useEffect(() => {
    const request = new AbortController();

    setLoadError(null);
    dot11Service.findConnectBandit(id, organizationId, tenantId, setBandit, setLoadError, request.signal);

    return () => request.abort();
  }, [id, organizationId, tenantId, revision]);

  useEffect(() => setToggling(false), [bandit, loadError]);

  const onToggleEnabled = (e) => {
    e.preventDefault();

    if (toggling) {
      return;
    }

    if (bandit.enabled && !confirm("Really disable this bandit? It is no longer detected and raises no alerts. "
        + "Detections that were recorded for it stay.")) {
      return;
    }

    setToggling(true);
    dot11Service.setBanditEnabled(SOURCE, bandit.id, organizationId, tenantId, !bandit.enabled, () => {
      toast.success(bandit.enabled ? "Bandit disabled." : "Bandit enabled.");
      setRevision(new Date());
    }, () => {
      toast.error(bandit.enabled ? "The bandit could not be disabled." : "The bandit could not be enabled.");
      setToggling(false);
    });
  }

  if (loadError && !bandit) {
    return (
        <div className="alert alert-warning">
          {loadError.response && loadError.response.status === 404
              ? "Bandit not found. It may no longer be part of the definitions from Nzyme Connect."
              : "The bandit could not be loaded."}{" "}
          <Link to={ApiRoutes.DOT11.BANDITS.DEFINITIONS}>Back to Bandit Definitions</Link>
        </div>
    )
  }

  if (!bandit) {
    return <LoadingSpinner />
  }

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-12">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item"><Link to={ApiRoutes.DOT11.OVERVIEW}>WiFi</Link></li>
                <li className="breadcrumb-item">
                  <Link to={ApiRoutes.DOT11.BANDITS.DEFINITIONS}>Bandit Definitions</Link>
                </li>
                <li className="breadcrumb-item active text-break" aria-current="page">{bandit.name}</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-8">
            <h1 className="text-break">Bandit &quot;{bandit.name}&quot;</h1>
          </div>

          <div className="col-4 text-end">
            <PageActions back={ApiRoutes.DOT11.BANDITS.DEFINITIONS} help={BANDITS_HELP_LINKS.DEFINITIONS}>
              <PageAction to={createBanditExclusionLink({bandit_source: "CONNECT", bandit_id: bandit.id})}>
                Create Exclusion
              </PageAction>
              <PageAction onClick={onToggleEnabled} disabled={toggling}>
                {bandit.enabled ? "Disable Bandit" : "Enable Bandit"}
              </PageAction>
            </PageActions>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Details" helpLink={BANDITS_HELP_LINKS.DEFINITIONS} />

                <dl className="mb-0">
                  <dt>Name</dt>
                  <dd className="text-break">{bandit.name}</dd>
                  <dt>Category</dt>
                  <dd className="text-break">{bandit.category ? <bdi>{bandit.category}</bdi> : <span className="text-muted">None</span>}</dd>
                  <dt>Source</dt>
                  <dd>Nzyme Connect</dd>
                  {bandit.level ?
                      <React.Fragment>
                        <dt>Level</dt>
                        <dd>{connectLevelToName(bandit.level)}</dd>
                      </React.Fragment> : null}
                  <dt>ID</dt>
                  <dd className="text-break">{bandit.id}</dd>
                  <dt>Status</dt>
                  <dd>{bandit.enabled ? "Enabled" : <span className="text-warning">Disabled</span>}</dd>
                  {bandit.enabled ? null :
                      <React.Fragment>
                        <dt>Disabled</dt>
                        <dd className="text-break" title={moment(bandit.disabled_at).fromNow()}>
                          {moment(bandit.disabled_at).format()}
                          {bandit.disabled_by_name ? <span> by <bdi>{bandit.disabled_by_name}</bdi></span> : null}
                        </dd>
                      </React.Fragment>}
                  <dt>Description</dt>
                  <dd className="mb-0">
                    {bandit.description ?
                        <span className="text-break" style={{whiteSpace: "pre-wrap"}}>{bandit.description}</span>
                        : <span className="text-muted">No description.</span>}
                  </dd>
                </dl>
              </div>
            </div>
          </div>

          <div className="col-xl-12 col-xxl-6 mt-3 mt-xxl-0">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Detections" helpLink={BANDITS_HELP_LINKS.DETECTIONS} />

                <p>
                  A BSSID that matches one of the rules of this bandit is recorded as a detection of it. An exclusion
                  keeps a BSSID, an SSID or a fingerprint from being detected as this bandit, or switches this
                  bandit off.
                </p>

                <div>
                  <PivotLink to={banditDetectionsLink("CONNECT", bandit.id, Presets.ALL_TIME)}>
                    Detections of This Bandit
                  </PivotLink>
                </div>

                <div>
                  <PivotLink to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DEVICE_DEFINITIONS.DETAILS(bandit.id)}>
                    Device Definition of This Bandit
                  </PivotLink>
                </div>
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
