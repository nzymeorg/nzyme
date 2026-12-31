import React from "react";
import AlertSubscriptionsTable from "./AlertSubscriptionsTable";
import WildcardAlertSubscriptions from "./WildcardAlertSubscriptions";
import usePageTitle from "../../../util/UsePageTitle";
import PageActions from "../../shared/PageActions";
import CardTitleWithControls from "../../shared/CardTitleWithControls";

function AlertSubscriptionsPage() {

  usePageTitle("Alert Subscriptions");

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-10">
            <h1>Alert Subscriptions</h1>
          </div>

          <div className="col-md-2">
            <span className="float-end">
              <PageActions help="https://go.nzyme.org/detection-alerts-subscriptions" />
            </span>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Alert Subscriptions" />

                <AlertSubscriptionsTable />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-md-12">
            <div className="card">
              <div className="card-body">
                <CardTitleWithControls title="Wildcard Alert Subscriptions" />

                <p className="text-muted">
                  You can use <i>Wildcard Alert Subscriptions</i> to subscribe an action to all detection alert
                  types. By using this method, you don&apos;t have to manually assign the action to all alert types.
                </p>

                <WildcardAlertSubscriptions />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}

export default AlertSubscriptionsPage;