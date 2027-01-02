import RESTClient from "../util/RESTClient";

class MonitorsService {

  findOne(id, organizationId, tenantId, setMonitor, onError = undefined, signal = undefined) {
    RESTClient.get(`/monitors/show/${id}`,
      { organization_id: organizationId, tenant_id: tenantId },
      function (response) {
        setMonitor(response.data);
      }, onError, signal)
  }

  findDetectionsTimelineOfMonitor(id, limit, offset, setDetections) {
    RESTClient.get(`/monitors/show/${id}/detections/timeline`,
      { limit: limit, offset: offset },
      function (response) {
        setDetections(response.data);
      })
  }

  findAllOfType(monitorType, organizationId, tenantId, limit, offset, setMonitors) {
    RESTClient.get(`/monitors/type/${monitorType}`,
      { limit: limit, offset: offset, organization_id: organizationId, tenant_id: tenantId },
      function (response) {
        setMonitors(response.data);
      })
  }

  findAllOfSubsystem(subsystem, source, organizationId, tenantId, filters, orderColumn, orderDirection, limit, offset, setMonitors) {
    RESTClient.get(`/monitors/subsystem/${subsystem}`,
      { source: source, limit: limit, offset: offset, organization_id: organizationId, tenant_id: tenantId,
        filters: filters, order_column: orderColumn, order_direction: orderDirection },
      function (response) {
        setMonitors(response.data);
      })
  }

  createMonitor(monitorType, name, description, taps, locationId, trigger_condition, interval, lookback, alertingEnabled, filters, organizationId, tenantId, successCallback, errorCallback) {
    const tapsParam = (taps && taps === "*") ? null : taps;

    RESTClient.post(`/monitors/type/${monitorType}`,{
      name: name,
      description: description,
      taps: tapsParam,
      location_id: locationId ? locationId : null,
      trigger_condition: trigger_condition,
      interval: interval,
      lookback: lookback,
      alerting_enabled: alertingEnabled,
      filters: JSON.stringify(filters),
      organization_id: organizationId,
      tenant_id: tenantId,
    }, successCallback, errorCallback);
  }

  updateMonitorMetadata(id, name, description, locationId, trigger_condition, interval, lookback, alertingEnabled, successCallback, errorCallback) {
    RESTClient.put(`/monitors/show/${id}`,{
      name: name,
      description: description,
      location_id: locationId ? locationId : null,
      trigger_condition: trigger_condition,
      interval: interval,
      lookback: lookback,
      alerting_enabled: alertingEnabled
    }, successCallback, errorCallback);
  }

  updateMonitorFilterInformation(id, taps, filters, successCallback, errorCallback) {
    const tapsParam = (taps && taps === "*") ? null : taps;

    RESTClient.put(`/monitors/show/${id}`,{
      taps: tapsParam,
      filters: JSON.stringify(filters)
    }, successCallback, errorCallback);
  }

  updateMonitorTaps(id, taps, successCallback, errorCallback) {
    RESTClient.put(`/monitors/show/${id}/taps`, {taps: (taps && taps === "*") ? null : taps},
      successCallback, errorCallback);
  }

  setMonitorEnabled(id, enabled, successCallback, errorCallback) {
    RESTClient.put(`/monitors/show/${id}/enabled/${enabled}`, {}, successCallback, errorCallback);
  }

  setMonitorAlerting(id, enabled, successCallback, errorCallback) {
    RESTClient.put(`/monitors/show/${id}/alerting/${enabled}`, {}, successCallback, errorCallback);
  }

  deleteMonitor(id, onSuccess, onError = undefined) {
    RESTClient.delete(`/monitors/show/${id}`, onSuccess, onError)
  }

  findConnectDefinitions(subsystem, organizationId, tenantId, filters, orderColumn, orderDirection, limit, offset,
                         setDefinitions, onError = undefined, signal = undefined) {
    RESTClient.get(`/monitors/connect/subsystem/${subsystem}/definitions`,
      { organization_id: organizationId, tenant_id: tenantId, filters: filters, order_column: orderColumn,
        order_direction: orderDirection, limit: limit, offset: offset },
      (response) => setDefinitions(response.data), onError, signal)
  }

  findConnectDefinition(id, organizationId, tenantId, setDefinition, onError = undefined, signal = undefined) {
    RESTClient.get("/monitors/connect/definitions/show/" + encodeURIComponent(id),
      { organization_id: organizationId, tenant_id: tenantId },
      (response) => setDefinition(response.data), onError, signal)
  }

  countConnectDefinitionMatches(id, organizationId, tenantId, setMatches, onError = undefined, signal = undefined) {
    RESTClient.get("/monitors/connect/definitions/show/" + encodeURIComponent(id) + "/matches",
      { organization_id: organizationId, tenant_id: tenantId },
      (response) => setMatches(response.data), onError, signal)
  }

  enableConnectDefinition(id, organizationId, tenantId, successCallback, errorCallback) {
    RESTClient.post("/monitors/connect/definitions/show/" + encodeURIComponent(id) + "/enable",
      { organization_id: organizationId, tenant_id: tenantId }, successCallback, errorCallback)
  }

  enableConnectDefinitions(ids, organizationId, tenantId, onSuccess, onError) {
    RESTClient.put("/monitors/connect/definitions/many/enable",
      { organization_id: organizationId, tenant_id: tenantId, ids: ids },
      (response) => onSuccess(response.data), onError)
  }

  applyToMonitors(action, uuids, organizationId, tenantId, onSuccess, onError) {
    RESTClient.put(`/monitors/organization/${organizationId}/tenant/${tenantId}/many/${action}`,
      { uuids: uuids }, (response) => onSuccess(response.data), onError)
  }

  findExclusions(monitorId, setExclusions, onError = undefined, signal = undefined) {
    RESTClient.get(`/monitors/exclusions/monitor/${monitorId}`, {},
      (response) => setExclusions(response.data), onError, signal)
  }

  findExclusion(monitorId, uuid, setExclusion, onError = undefined, signal = undefined) {
    RESTClient.get(`/monitors/exclusions/monitor/${monitorId}/show/${uuid}`, {},
      (response) => setExclusion(response.data), onError, signal)
  }

  createExclusion(monitorId, exclusion, successCallback, errorCallback) {
    RESTClient.post(`/monitors/exclusions/monitor/${monitorId}`, exclusion, successCallback, errorCallback)
  }

  updateExclusion(monitorId, uuid, exclusion, successCallback, errorCallback) {
    RESTClient.put(`/monitors/exclusions/monitor/${monitorId}/show/${uuid}`, exclusion, successCallback, errorCallback)
  }

  setExclusionEnabled(monitorId, uuid, enabled, successCallback, errorCallback = undefined) {
    RESTClient.put(`/monitors/exclusions/monitor/${monitorId}/show/${uuid}/enabled/${enabled}`, {},
      successCallback, errorCallback)
  }

  deleteExclusion(monitorId, uuid, successCallback, errorCallback = undefined) {
    RESTClient.delete(`/monitors/exclusions/monitor/${monitorId}/show/${uuid}`, successCallback, errorCallback)
  }

}

export default MonitorsService;