import RESTClient from '../../util/RESTClient'
import {detailsError, orTooMuchData, tapsList} from "./RemoteSessionService";

const ROOT = "/ethernet/snmp/pairs";

export default class SNMPService {

  findAllPairs(organizationId, tenantId, timeRange, filters, orderColumn, orderDirection, taps, limit, offset, setPairs) {
    RESTClient.get(ROOT, { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, order_column: orderColumn, order_direction: orderDirection, taps: tapsList(taps), limit: limit, offset: offset },
        (response) => setPairs(response.data), orTooMuchData(setPairs)
    )
  }

  findPair(pairKey, organizationId, tenantId, timeRange, taps, setPair, onNotFound, onFailed) {
    RESTClient.get(`${ROOT}/show/${encodeURIComponent(pairKey)}`, { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, taps: tapsList(taps) },
        (response) => setPair(response.data), detailsError(onNotFound, onFailed)
    )
  }

  // Named like the session services, so that the shared chart and histogram components can use this service.
  getActiveSessionCountHistogram(setHistogram, timeRange, filters, taps) {
    RESTClient.get(`${ROOT}/messages/histogram`, {
        filters: filters,
        time_range: timeRange,
        taps: tapsList(taps),
      }, (response) => setHistogram(response.data), orTooMuchData(setHistogram)
    )
  }

  getTopHistogram(name, setHistogram, organizationId, tenantId, timeRange, orderColumn, orderDirection, limit, offset, filters, taps) {
    RESTClient.get(`${ROOT}/${name}/top/histogram`, {
        organization_id: organizationId,
        tenant_id: tenantId,
        filters: filters,
        time_range: timeRange,
        taps: tapsList(taps),
        order_column: orderColumn,
        order_direction: orderDirection,
        limit: limit,
        offset: offset
      }, (response) => setHistogram(response.data), orTooMuchData(setHistogram)
    )
  }

}
