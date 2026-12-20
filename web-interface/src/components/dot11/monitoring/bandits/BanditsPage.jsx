import {Link} from "react-router-dom";
import React from "react";
import BuiltinBanditsTable from "./BuiltinBanditsTable";
import SectionMenuBar from "../../../shared/SectionMenuBar";
import ApiRoutes from "../../../../util/ApiRoutes";
import {MONITORING_MENU_ITEMS} from "../Dot11MonitoringMenuItems";
import CustomBanditsTable from "./CustomBanditsTable";
import BanditsConfiguration from "./BanditsConfiguration";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import usePageTitle from "../../../../util/UsePageTitle";
import PageActions from "../../../shared/PageActions";

export default function BanditsPage() {

  usePageTitle("Bandits");

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-10">
            <SectionMenuBar items={MONITORING_MENU_ITEMS}
                            activeRoute={ApiRoutes.DOT11.MONITORING.BANDITS.INDEX} />
          </div>

          <div className="col-md-2">
            <span className="float-end"><PageActions help="https://go.nzyme.org/wifi-bandits" /></span>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <h3>Bandits</h3>

                <p className="text-muted mb-0">
                  All Nzyme taps are constantly looking for known attack platforms, called <i>bandits</i>. A detected
                  custom bandit raises an alert. A detected built-in bandit raises an alert if alerts on built-in
                  bandits are enabled.
                </p>
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <h3>Built-In Bandits</h3>

                <p className="text-muted">
                  The built-in bandits ship with Nzyme.
                </p>

                <BanditsConfiguration />

                <BuiltinBanditsTable />
              </div>
            </div>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-6">
            <div className="card">
              <div className="card-body">
                <h3>Custom Bandits</h3>

                <p className="text-muted">
                  You can define and manage your own bandit definitions.
                </p>

                <CustomBanditsTable />

                <Link to={ApiRoutes.DOT11.MONITORING.BANDITS.CREATE}
                   className="btn btn-sm btn-secondary">
                  Create Custom Bandit
                </Link>
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}