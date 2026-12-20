import React from "react";
import numeral from "numeral";
import ApiRoutes from "../../../../util/ApiRoutes";
import Dot11MacAddress from "../../../shared/context/macs/Dot11MacAddress";

function SSIDAccessPointClients(props) {

  const clients = props.clients.filter(c => c);
  const total = props.total;
  const limit = props.limit;

  if (!clients || clients.length === 0) {
    return (
        <div className="alert alert-info mb-0">
          No clients have been recorded.
        </div>
    )
  }

  const limitNote = (className) => {
    if (total <= clients.length) {
      return null;
    }

    return (
        <p className={"text-muted " + className}>
          The list is limited to the {numeral(limit).format("0,0")} clients seen last.
        </p>
    )
  }

  return (
      <React.Fragment>
        <p className="mb-1">Total Clients: {numeral(total).format("0,0")}</p>

        <table className="table table-sm table-hover table-striped mb-0">
          <thead>
          <tr>
            <th>Client Address</th>
            <th>OUI / Vendor</th>
          </tr>
          </thead>
          <tbody>
          {clients.slice(0,5).map(function (client, i) {
            return (
                <tr key={"client-" + i}>
                  <td>
                    <Dot11MacAddress addressWithContext={client.mac}
                                     href={ApiRoutes.DOT11.CLIENTS.DETAILS(client.mac.address)} />
                  </td>
                  <td>{client.mac.oui ? client.mac.oui : "Unknown"}</td>
                </tr>
                )
          })}
          {clients.length > 5 ? <tr><td colSpan={2} className="text-center"><a href="#" data-bs-toggle="modal" data-bs-target="#ssid-bssid-clients">Show more clients</a></td></tr> : null }
          </tbody>
        </table>

        {limitNote("mt-2 mb-0")}

        <div className="modal configuration-dialog" id="ssid-bssid-clients"
             data-bs-keyboard="true" data-bs-backdrop="static" tabIndex="-1"
             aria-labelledby="staticBackdropLabel" aria-hidden="true">
          <div className="modal-dialog">
            <div className="modal-content">
              <div className="modal-header">
                <h3 className="modal-title">Clients of BSSID</h3>
                <button type="button" className="btn-close" data-bs-dismiss="modal" aria-label="Close"></button>
              </div>

              <div className="modal-body">
                {limitNote("mb-2")}

                <table className="table table-sm table-hover table-striped mb-0">
                  <thead>
                  <tr>
                    <th>Client Address</th>
                    <th>OUI / Vendor</th>
                  </tr>
                  </thead>
                  <tbody>
                  {clients.map(function (client, i) {
                    return (
                        <tr key={"client-" + i}>
                          <td>
                            <Dot11MacAddress addressWithContext={client.mac}
                                             href={ApiRoutes.DOT11.CLIENTS.DETAILS(client.mac.address)} />
                          </td>
                          <td>{client.mac.oui ? client.mac.oui : "Unknown"}</td>
                        </tr>
                    )
                  })}
                  </tbody>
                </table>
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}

export default SSIDAccessPointClients;
