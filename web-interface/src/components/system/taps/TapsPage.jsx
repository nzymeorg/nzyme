import React, { useEffect, useState } from 'react'
import TapsService from '../../../services/TapsService'
import TapsTable from './TapsTable'
import ApiRoutes from "../../../util/ApiRoutes";
import useSelectedTenant from "../tenantselector/useSelectedTenant";
import usePageTitle from "../../../util/UsePageTitle";
import PageActions, {PageAction} from "../../shared/PageActions";

const tapsService = new TapsService()

function TapsPage () {

  usePageTitle("Taps");

  const [organizationId, tenantId] = useSelectedTenant();

  const [taps, setTaps] = useState(null)

  useEffect(() => {
    tapsService.findAllTaps(organizationId, tenantId, setTaps)
  }, [organizationId, tenantId])

  return (
    <React.Fragment>
      <div className="row">
        <div className="col-md-10">
          <h1>Taps</h1>
        </div>
        <div className="col-md-2 text-end">
          <PageActions>
            <PageAction to={ApiRoutes.SYSTEM.AUTHENTICATION.MANAGEMENT.TAPS.CREATE(organizationId, tenantId)}>
              Add Tap
            </PageAction>
          </PageActions>
        </div>
      </div>

      <div className="row mt-3">
        <div className="col-md-12">
          <div className="card">
            <div className="card-body">
              <TapsTable taps={taps} />
            </div>
          </div>
        </div>
      </div>
    </React.Fragment>
  )
}

export default TapsPage
