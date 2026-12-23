import RESTClient from '../../util/RESTClient'
import {toast} from "react-toastify";

export const tapsList = (taps) => Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null);

// The node answers 422 when a request ran into its time limit. The component shows that in place of the data.
export const TOO_MUCH_DATA = {too_much_data: true};

export const orTooMuchData = (setData) => (error) => {
  if (error.response.status === 422) {
    setData(TOO_MUCH_DATA);
  } else {
    toast.error('REST call failed. (HTTP ' + error.response.status + ')');
  }
}

// A details request answers 404 for what the selected taps did not record. Everything else is a failure.
export const detailsError = (onNotFound, onFailed) => (error) => {
  if (error.response && error.response.status === 404) {
    onNotFound();
  } else {
    onFailed(error);
  }
}

export default class RemoteSessionService {

  constructor(protocol) {
    this.root = `/ethernet/${protocol}/sessions`;
  }

  findAllSessions(organizationId, tenantId, timeRange, filters, orderColumn, orderDirection, taps, limit, offset, setSessions) {
    RESTClient.get(this.root, { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, order_column: orderColumn, order_direction: orderDirection, taps: tapsList(taps), limit: limit, offset: offset },
        (response) => setSessions(response.data), orTooMuchData(setSessions)
    )
  }

  findSession(sessionId, organizationId, tenantId, taps, setSession, onNotFound, onFailed) {
    RESTClient.get(`${this.root}/show/${encodeURIComponent(sessionId)}`, { organization_id: organizationId, tenant_id: tenantId, taps: tapsList(taps) },
        (response) => setSession(response.data), detailsError(onNotFound, onFailed)
    )
  }

  getActiveSessionCountHistogram(setHistogram, timeRange, filters, taps) {
    RESTClient.get(`${this.root}/active/histogram`, {
        filters: filters,
        time_range: timeRange,
        taps: tapsList(taps),
      }, (response) => setHistogram(response.data), orTooMuchData(setHistogram)
    )
  }

  getTopHistogram(name, setHistogram, organizationId, tenantId, timeRange, orderColumn, orderDirection, limit, offset, filters, taps) {
    RESTClient.get(`${this.root}/${name}/top/histogram`, {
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
