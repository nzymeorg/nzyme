import React, {useEffect, useState} from "react";
import {Link, Navigate, useParams} from "react-router-dom";
import {toast} from "react-toastify";
import Dot11Service from "../../../services/Dot11Service";
import ApiRoutes from "../../../util/ApiRoutes";
import LoadingSpinner from "../../misc/LoadingSpinner";
import CustomBanditForm from "./CustomBanditForm";
import usePageTitle from "../../../util/UsePageTitle";
import PageActions from "../../shared/PageActions";
import CardTitleWithControls from "../../shared/CardTitleWithControls";
import {BANDITS_HELP_LINKS} from "./BanditLinks";

const dot11Service = new Dot11Service();

export default function EditCustomBanditPage() {

  const {id} = useParams();

  const [bandit, setBandit] = useState(null);
  const [loadError, setLoadError] = useState(null);
  const [redirect, setRedirect] = useState(false);

  usePageTitle(bandit ? `Edit Bandit: ${bandit.name}` : "Edit Bandit");

  useEffect(() => {
    const request = new AbortController();

    setBandit(null);
    setLoadError(null);
    dot11Service.findCustomBandit(id, setBandit, setLoadError, request.signal);

    return () => request.abort();
  }, [id]);

  const save = (changed, onError) => {
    dot11Service.editCustomBandit(id, changed, () => {
      toast.success("Custom bandit updated.");
      setRedirect(true);
    }, onError);
  }

  if (redirect) {
    return <Navigate to={ApiRoutes.DOT11.BANDITS.CUSTOM_DETAILS(id)} />
  }

  if (loadError) {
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
                <li className="breadcrumb-item text-break">
                  <Link to={ApiRoutes.DOT11.BANDITS.CUSTOM_DETAILS(id)}>{bandit.name}</Link>
                </li>
                <li className="breadcrumb-item active" aria-current="page">Edit</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-8">
            <h1 className="text-break">Edit Custom Bandit &quot;{bandit.name}&quot;</h1>
          </div>

          <div className="col-4 text-end">
            <PageActions back={ApiRoutes.DOT11.BANDITS.CUSTOM_DETAILS(id)} help={BANDITS_HELP_LINKS.CUSTOM} />
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Custom Bandit" helpLink={BANDITS_HELP_LINKS.CUSTOM} />

                <CustomBanditForm key={bandit.id} bandit={bandit} submitText="Save Changes" onSubmit={save} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}
