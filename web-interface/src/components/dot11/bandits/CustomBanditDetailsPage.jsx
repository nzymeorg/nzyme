import React, {useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import moment from "moment";
import numeral from "numeral";
import {toast} from "react-toastify";
import ApiRoutes from "../../../util/ApiRoutes";
import Dot11Service from "../../../services/Dot11Service";
import LoadingSpinner from "../../misc/LoadingSpinner";
import usePageTitle from "../../../util/UsePageTitle";
import PageActions, {PageAction} from "../../shared/PageActions";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import PivotLink from "../../shared/PivotLink";
import {Presets} from "../../shared/timerange/TimeRange";
import {BANDITS_HELP_LINKS, banditDetectionsLink, createBanditExclusionLink} from "./BanditLinks";
import BanditRulesTable from "./BanditRulesTable";
import useBanditRuleOptions from "./useBanditRuleOptions";

const dot11Service = new Dot11Service();

export default function CustomBanditDetailsPage() {

  const {id} = useParams();

  const [bandit, setBandit] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [redirect, setRedirect] = useState(false);
  const options = useBanditRuleOptions();

  usePageTitle(bandit ? `Bandit: ${bandit.name}` : "Bandit Details");

  useEffect(() => {
    const request = new AbortController();

    setBandit(null);
    setLoadError(null);
    dot11Service.findCustomBandit(id, setBandit, setLoadError, request.signal);

    return () => request.abort();
  }, [id]);

  const onDelete = (e) => {
    e.preventDefault();

    if (!confirm("Really delete this bandit? Detections that were recorded for it stay.")) {
      return;
    }

    dot11Service.deleteCustomBandit(bandit.id, () => {
      toast.success("Custom bandit deleted.");
      setRedirect(true);
    });
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.DOT11.BANDITS.DEFINITIONS} />
  }

  if (loadError && !bandit) {
    return (
        <div className="alert alert-warning">
          {loadError.response && loadError.response.status === 404
              ? "Bandit not found." : "The bandit could not be loaded."}{" "}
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
            <h1 className="text-break">Custom Bandit &quot;{bandit.name}&quot;</h1>
          </div>

          <div className="col-4 text-end">
            <PageActions back={ApiRoutes.DOT11.BANDITS.DEFINITIONS} help={BANDITS_HELP_LINKS.CUSTOM}>
              <PageAction to={ApiRoutes.DOT11.BANDITS.EDIT(bandit.id)}>Edit</PageAction>
              <PageAction to={createBanditExclusionLink({bandit_source: "CUSTOM", bandit_id: bandit.id})}>
                Create Exclusion
              </PageAction>
              <PageAction onClick={onDelete} danger={true}>Delete</PageAction>
            </PageActions>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Details" helpLink={BANDITS_HELP_LINKS.CUSTOM} />

                <dl className="mb-0">
                  <dt>Name</dt>
                  <dd className="text-break">{bandit.name}</dd>
                  <dt>Source</dt>
                  <dd>Custom</dd>
                  <dt>Description</dt>
                  <dd>
                    {bandit.description ?
                        <span className="text-break" style={{whiteSpace: "pre-wrap"}}>{bandit.description}</span>
                        : <span className="text-muted">No description.</span>}
                  </dd>
                  <dt>Created</dt>
                  <dd title={moment(bandit.created_at).fromNow()}>{moment(bandit.created_at).format()}</dd>
                  <dt>Last Updated</dt>
                  <dd className="mb-0" title={moment(bandit.updated_at).fromNow()}>
                    {moment(bandit.updated_at).format()}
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
                  A BSSID that matches one of the rules below is recorded as a detection of this bandit. A change
                  of the rules applies to what taps report within 30 seconds.
                </p>

                <PivotLink to={banditDetectionsLink("CUSTOM", bandit.id, Presets.ALL_TIME)}>
                  Detections of This Bandit
                </PivotLink>
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Rules" helpLink={BANDITS_HELP_LINKS.RULES} />

                {bandit.unusable_rules > 0 ?
                    <div className="alert alert-warning">
                      {numeral(bandit.unusable_rules).format("0,0")}{" "}
                      {bandit.unusable_rules === 1 ? "stored rule" : "stored rules"} cannot be used by this version
                      of Nzyme and {bandit.unusable_rules === 1 ? "is" : "are"} not shown. Saving the bandit removes
                      them.
                    </div> : null}

                <BanditRulesTable rules={bandit.rules} options={options} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
