import React from "react";
import {Link} from "react-router-dom";
import ApiRoutes from "../../../../util/ApiRoutes";
import {
  countryCodeToName,
  INVALID_COUNTRY_CODE,
  NO_COUNTRY_CODE
} from "../../../dot11/monitoring/CountryCodes";

function MonitorCountryAlertDetails(props) {

  const attributes = props.alert.attributes;

  const observed = () => {
    switch (attributes.country_code) {
      case NO_COUNTRY_CODE:
        return "The network was advertised in beacons or probe responses that carry no country code, and that is "
            + "not one of the expected values of the monitored network.";
      case INVALID_COUNTRY_CODE:
        return "The network was advertised in beacons or probe responses whose country is not a country code, and "
            + "that is not one of the expected values of the monitored network.";
      default:
        return "The network was advertised in beacons or probe responses with a country code that is not one of "
            + "the expected values of the monitored network.";
    }
  }

  return (
      <React.Fragment>
        <div className="row mt-3">
          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <h3>Details</h3>
                <dl>
                  <dt>Observed Country Code</dt>
                  <dd>
                    {attributes.country_code ? countryCodeToName(attributes.country_code)
                        : <span className="text-muted">Unknown</span>}
                  </dd>
                  <dt>BSSID</dt>
                  <dd>
                    {attributes.bssid ?
                        <Link to={ApiRoutes.DOT11.NETWORKS.BSSIDS.DETAILS(attributes.bssid)}>{attributes.bssid}</Link>
                        : <span className="text-muted">Unknown</span>}
                  </dd>
                </dl>

                <p className="mb-0 mt-2">
                  {observed()} The access points of a network send the country they are configured for. An access
                  point that is not one of yours and was set up with another country or without one differs here.
                </p>
              </div>
            </div>
          </div>

          <div className="col-md-6">
            <div className="card">
              <div className="card-body">
                <h3>Possible false-positives</h3>

                <p>
                  These circumstances can lead to false-positive alerts of this type:
                </p>

                <ul className="mb-0">
                  <li>A firmware update changed what your access points send.</li>
                  <li>The configuration of your access points was changed and the expected country codes of the
                    monitored network were not.</li>
                </ul>
              </div>
            </div>
          </div>
        </div>
      </React.Fragment>
  )

}

export default MonitorCountryAlertDetails;
