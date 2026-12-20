import React, {useContext, useEffect, useState} from "react";
import ApiRoutes from "../../../util/ApiRoutes";
import usePageTitle from "../../../util/UsePageTitle";
import PageActions, {PageAction} from "../../shared/PageActions";
import {UserContext} from "../../../App";
import {userHasPermission} from "../../../util/Tools";
import NetworkContextTable from "./NetworkContextTable";
import NetworkContextSegmentsHint from "./NetworkContextSegmentsHint";

export default function NetworksContextPage() {

  usePageTitle("Context: Networks");

  const user = useContext(UserContext);
  const canManage = userHasPermission(user, "network_context_manage");

  const [addressFilter, setAddressFilter] = useState("");
  const [addressFilterRevision, setAddressFilterRevision] = useState(0);

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-8">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item">Context</li>
                <li className="breadcrumb-item active">Networks</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row">
          <div className="col-md-8">
            <h1>
              Context: Networks
            </h1>
          </div>

          <div className="col-md-4 text-end">
            <PageActions help="https://go.nzyme.org/context">
              {canManage ?
                  <PageAction to={ApiRoutes.CONTEXT.NETWORKS.CREATE}>Create Context</PageAction> : null}
            </PageActions>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-8">
            <div className="card">
              <div className="card-body">
                <h3>All Networks with Context</h3>

                <NetworkContextSegmentsHint />

                <div className="row mb-3">
                  <div className="col-xl-12 col-xxl-8">
                    <div className="input-group">
                      <input type="text" className="form-control" id="macAddress"
                             autoComplete="off"
                             value={addressFilter} onChange={(e) => { setAddressFilter(e.target.value.toUpperCase()) }}
                             onKeyDown={(e) => {
                               if (e.key === "Enter") {
                                 e.preventDefault();
                                 setAddressFilterRevision(prevRev => prevRev + 1);
                               }
                             }} />
                      <div className="input-group-append">
                        <button className="btn btn-outline-secondary"
                                onClick={() => setAddressFilterRevision(prevRev => prevRev + 1)}>
                          Filter Network
                        </button>
                      </div>
                    </div>
                  </div>
                </div>

                <NetworkContextTable addressFilter={addressFilter} addressFilterRevision={addressFilterRevision} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}