import React, {useContext, useState} from "react";
import ApiRoutes from "../../../util/ApiRoutes";
import MacAddressContextTable from "./MacAddressContextTable";
import usePageTitle from "../../../util/UsePageTitle";
import PageActions, {PageAction} from "../../shared/PageActions";
import {UserContext} from "../../../App";
import {userHasPermission} from "../../../util/Tools";

function MacAddressContextPage() {

  usePageTitle("Context: MAC Addresses");

  const user = useContext(UserContext);
  const canManage = userHasPermission(user, "mac_context_manage");

  const [addressFilter, setAddressFilter] = useState("");
  const [addressFilterRevision, setAddressFilterRevision] = useState(0);

  return (
      <React.Fragment>
        <div className="row">
          <div className="col-md-8">
            <nav aria-label="breadcrumb">
              <ol className="breadcrumb">
                <li className="breadcrumb-item">Context</li>
                <li className="breadcrumb-item active" aria-current="page">MAC Addresses</li>
              </ol>
            </nav>
          </div>
        </div>

        <div className="row">
          <div className="col-md-8">
            <h1>
              Context: MAC Addresses
            </h1>
          </div>

          <div className="col-md-4 text-end">
            <PageActions help="https://go.nzyme.org/context">
              {canManage ?
                  <PageAction to={ApiRoutes.CONTEXT.MAC_ADDRESSES.CREATE}>Create Context</PageAction> : null}
            </PageActions>
          </div>
        </div>

        <div className="row mt-3">
          <div className="col-xl-12 col-xxl-8">
            <div className="card">
              <div className="card-body">
                <h3>All MAC Addresses with Context</h3>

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
                          Filter MAC Address
                        </button>
                      </div>
                    </div>
                  </div>
                </div>

                <MacAddressContextTable addressFilter={addressFilter} addressFilterRevision={addressFilterRevision} />
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}

export default MacAddressContextPage;