import RESTClient from "../../util/RESTClient";

export default class DeviceRecognitionService {

  getStatus(organizationId, tenantId, setStatus) {
    RESTClient.get("/ethernet/assets/recognition/status", {organization_id: organizationId, tenant_id: tenantId},
      (response) => setStatus(response.data));
  }

  findAllCategories(organizationId, tenantId, setCategories) {
    RESTClient.get("/ethernet/assets/recognition/categories", {organization_id: organizationId, tenant_id: tenantId},
      (response) => setCategories(response.data.categories));
  }

  findAllDefinitions(organizationId, tenantId, category, vampiresOnly, query, limit, offset, setDefinitions) {
    RESTClient.get("/ethernet/assets/recognition/definitions", {
      organization_id: organizationId, tenant_id: tenantId, category: category ? category : undefined,
      vampires_only: vampiresOnly, query: query ? query : undefined, limit: limit, offset: offset
    }, (response) => setDefinitions(response.data));
  }

  findDefinitions(organizationId, tenantId, filters, orderColumn, orderDirection, limit, offset, setDefinitions) {
    RESTClient.get("/ethernet/assets/recognition/definitions", {
      organization_id: organizationId, tenant_id: tenantId, filters: filters, order_column: orderColumn,
      order_direction: orderDirection, limit: limit, offset: offset
    }, (response) => setDefinitions(response.data));
  }

  findDefinition(id, organizationId, tenantId, setDefinition, onError = undefined) {
    RESTClient.get(`/ethernet/assets/recognition/definitions/show/${encodeURIComponent(id)}`,
      {organization_id: organizationId, tenant_id: tenantId}, (response) => setDefinition(response.data), onError);
  }

  setDefinitionEnabled(id, organizationId, tenantId, enabled, successCallback) {
    RESTClient.put(`/ethernet/assets/recognition/organization/${organizationId}/tenant/${tenantId}/definitions/show/${encodeURIComponent(id)}/enabled/${enabled}`,
      {}, successCallback);
  }

  setCategoryEnabled(id, organizationId, tenantId, enabled, successCallback) {
    RESTClient.put(`/ethernet/assets/recognition/organization/${organizationId}/tenant/${tenantId}/categories/show/${encodeURIComponent(id)}/enabled/${enabled}`,
      {}, successCallback);
  }

  // A null "enabled" removes the setting of a definition.
  setDefinitionAlerting(id, organizationId, tenantId, alerting, successCallback, errorCallback) {
    RESTClient.put(`/ethernet/assets/recognition/organization/${organizationId}/tenant/${tenantId}/definitions/show/${encodeURIComponent(id)}/alerting`,
      alerting, successCallback, errorCallback);
  }

  setCategoryAlerting(id, organizationId, tenantId, alerting, successCallback, errorCallback) {
    RESTClient.put(`/ethernet/assets/recognition/organization/${organizationId}/tenant/${tenantId}/categories/show/${encodeURIComponent(id)}/alerting`,
      alerting, successCallback, errorCallback);
  }

  findRecognizedVampires(organizationId, tenantId, timeRange, filters, orderColumn, orderDirection, limit, offset,
                         setVampires) {
    RESTClient.get("/ethernet/assets/recognition/vampires", {
      organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters,
      order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset
    }, (response) => setVampires(response.data));
  }

  getVampireFindingsHistogram(kind, organizationId, tenantId, timeRange, filters, limit, offset, setHistogram) {
    RESTClient.get("/ethernet/assets/recognition/vampires/" + kind + "/histogram", {
      organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, limit: limit,
      offset: offset
    }, (response) => setHistogram(response.data));
  }

  getActiveVampiresHistogram(organizationId, tenantId, timeRange, setHistogram) {
    RESTClient.get("/ethernet/assets/recognition/vampires/active/histogram", {
      organization_id: organizationId, tenant_id: tenantId, time_range: timeRange
    }, (response) => setHistogram(response.data));
  }

  findRecognitionsOfAsset(assetId, organizationId, tenantId, setRecognitions) {
    RESTClient.get(`/ethernet/assets/recognition/assets/show/${assetId}`,
      {organization_id: organizationId, tenant_id: tenantId}, (response) => setRecognitions(response.data));
  }

  findAllExclusions(organizationId, tenantId, filters, orderColumn, orderDirection, limit, offset, setExclusions) {
    RESTClient.get("/ethernet/assets/recognition/exclusions", {
      organization_id: organizationId, tenant_id: tenantId, filters: filters, order_column: orderColumn,
      order_direction: orderDirection, limit: limit, offset: offset
    }, (response) => setExclusions(response.data));
  }

  findExclusion(uuid, organizationId, tenantId, setExclusion, onError = undefined) {
    RESTClient.get(`/ethernet/assets/recognition/exclusions/show/${uuid}`, {organization_id: organizationId, tenant_id: tenantId},
      (response) => setExclusion(response.data), onError);
  }

  previewExclusion(organizationId, tenantId, exclusion, setImpact, errorCallback) {
    RESTClient.post(`/ethernet/assets/recognition/exclusions/organization/${organizationId}/tenant/${tenantId}/preview`,
      exclusion, (response) => setImpact(response.data), errorCallback);
  }

  createExclusion(organizationId, tenantId, exclusion, successCallback, errorCallback) {
    RESTClient.post(`/ethernet/assets/recognition/exclusions/organization/${organizationId}/tenant/${tenantId}`,
      exclusion, successCallback, errorCallback);
  }

  updateExclusion(uuid, organizationId, tenantId, exclusion, successCallback, errorCallback) {
    RESTClient.put(`/ethernet/assets/recognition/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}`,
      exclusion, successCallback, errorCallback);
  }

  setExclusionEnabled(uuid, organizationId, tenantId, enabled, successCallback) {
    RESTClient.put(`/ethernet/assets/recognition/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}/enabled/${enabled}`,
      {}, successCallback);
  }

  deleteExclusion(uuid, organizationId, tenantId, successCallback) {
    RESTClient.delete(`/ethernet/assets/recognition/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}`,
      successCallback);
  }

}
