import React, {useEffect, useState} from "react";
import {Link} from "react-router-dom";
import numeral from "numeral";
import ApiRoutes from "../../../../util/ApiRoutes";
import useSelectedTenant from "../../../system/tenantselector/useSelectedTenant";
import DeviceRecognitionService from "../../../../services/ethernet/DeviceRecognitionService";
import DeviceDefinitionLink from "../../../ethernet/assets/recognition/DeviceDefinitionLink";

const deviceRecognitionService = new DeviceRecognitionService();

export default function AssetVampireAlertDetails({alert}) {

  const a = alert.attributes;

  const [organizationId, tenantId] = useSelectedTenant();

  // The alert outlives the definition: a later release, or a cluster without definitions, no longer has it.
  const [definitionExists, setDefinitionExists] = useState(false);

  useEffect(() => {
    let current = true;

    setDefinitionExists(false);
    if (a.definition_id) {
      deviceRecognitionService.findDefinition(a.definition_id, organizationId, tenantId, () => {
        if (current) {
          setDefinitionExists(true);
        }
      }, () => {});
    }

    return () => { current = false; }
  }, [a.definition_id, organizationId, tenantId]);

  return (
    <React.Fragment>
      <div className="row mt-3">
        <div className="col-md-6">
          <div className="card">
            <div className="card-body">
              <h3>Details</h3>
              <dl>
                <dt>Asset</dt>
                <dd>
                  {a.asset_uuid ?
                    <Link to={ApiRoutes.ETHERNET.ASSETS.DETAILS(a.asset_uuid)}>Asset {a.mac}</Link>
                    : <span className="machine-data">{a.mac}</span>}
                </dd>
                <dt>MAC Address</dt>
                <dd><span className="machine-data">{a.mac}</span></dd>
                <dt>Recognized As</dt>
                <dd>
                  <DeviceDefinitionLink id={a.definition_id} name={a.definition_name} linked={definitionExists} />
                </dd>
                <dt>Category</dt>
                <dd>{a.category_name ? a.category_name : <span className="text-muted">n/a</span>}</dd>
                <dt>Vendor</dt>
                <dd>{a.vendor ? a.vendor : <span className="text-muted">n/a</span>}</dd>
                <dt>Score</dt>
                <dd>{numeral(a.score).format("0,0")}</dd>

                <p className="mb-0 mt-3">
                  The asset was recognized as a vampire, a device that is commonly unwanted on a network. The
                  asset page lists the evidence the recognition rests on.
                </p>
              </dl>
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
                <li>Devices of this kind that are known and approved, for example the KVM over IP devices of a lab
                  network. Add an exclusion that keeps them from raising this alert.</li>
                <li>A harmless device that is built on the same hardware or software as the vampire and shows the
                  same indicators.</li>
                <li>Several devices that share one MAC address, for example the clients behind a wireless bridge.
                  The indicators of all of them count for the one asset.</li>
              </ul>
            </div>
          </div>
        </div>
      </div>
    </React.Fragment>
  )

}
