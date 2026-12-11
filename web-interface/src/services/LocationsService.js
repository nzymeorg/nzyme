import RESTClient from '../util/RESTClient'

class LocationsService {

  findAll(organizationId, tenantId, setLocations) {
    RESTClient.get(`/locations/organizations/${organizationId}/tenants/${tenantId}`, {}, (response) => {
      setLocations(response.data)
    })
  }

  findNoLocation(organizationId, tenantId, setNoLocation) {
    RESTClient.get(`/locations/organizations/${organizationId}/tenants/${tenantId}/none`, {}, (response) => {
      setNoLocation(response.data)
    }, () => setNoLocation({name: "No Location", tap_count: 0, alert_count: 0, taps: []}))
  }

  findOne(locationId, organizationId, tenantId, setLocation, errorCallback = undefined) {
    RESTClient.get(`/locations/organizations/${organizationId}/tenants/${tenantId}/show/${locationId}`, {}, (response) => {
      setLocation(response.data)
    }, errorCallback)
  }

  create(organizationId, tenantId, name, description, latitude, longitude, successCallback, errorCallback) {
    RESTClient.post(`/locations/organizations/${organizationId}/tenants/${tenantId}`,
      {name: name, description: description, latitude: latitude, longitude: longitude}, successCallback, errorCallback)
  }

  update(locationId, organizationId, tenantId, name, description, latitude, longitude, successCallback, errorCallback) {
    RESTClient.put(`/locations/organizations/${organizationId}/tenants/${tenantId}/show/${locationId}`,
      {name: name, description: description, latitude: latitude, longitude: longitude}, successCallback, errorCallback)
  }

  delete(locationId, organizationId, tenantId, successCallback, errorCallback) {
    RESTClient.delete(`/locations/organizations/${organizationId}/tenants/${tenantId}/show/${locationId}`,
      successCallback, errorCallback)
  }

  setEnvironmentalAlertEventing(locationId, organizationId, tenantId, enabled, successCallback) {
    RESTClient.put(`/locations/organizations/${organizationId}/tenants/${tenantId}/show/${locationId}/environment/alerts/eventing/enabled/${enabled}`,
      {}, successCallback)
  }

  findBuilding(locationId, organizationId, tenantId, setBuilding, errorCallback) {
    RESTClient.get(`/locations/organizations/${organizationId}/tenants/${tenantId}/show/${locationId}/building`, {}, (response) => {
      setBuilding(response.data)
    }, errorCallback)
  }

  findPathLossExponentEstimate(locationId, floorId, organizationId, tenantId, setEstimate, errorCallback) {
    RESTClient.get(`/locations/organizations/${organizationId}/tenants/${tenantId}/show/${locationId}/floors/${floorId}/path-loss-exponent`,
      {}, (response) => setEstimate(response.data), errorCallback)
  }

  findAccessPointBssids(locationId, organizationId, tenantId, bssids, setBssids, errorCallback) {
    RESTClient.get(`/locations/organizations/${organizationId}/tenants/${tenantId}/show/${locationId}/building/bssids`,
      {bssids: bssids.join(",")}, (response) => setBssids(response.data), errorCallback)
  }

  saveBuilding(locationId, organizationId, tenantId, building, successCallback, errorCallback) {
    RESTClient.put(`/locations/organizations/${organizationId}/tenants/${tenantId}/show/${locationId}/building`, building,
      (response) => successCallback(response.data),
      (error) => errorCallback(
        error.response ? error.response.status : null,
        error.response && error.response.data && error.response.data.message ? error.response.data.message : null
      ));
  }

}

export default LocationsService;