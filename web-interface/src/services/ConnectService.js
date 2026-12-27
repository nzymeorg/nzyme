import RESTClient from "../util/RESTClient";

export default class ConnectService {

  getStatus(setStatus, errorCallback = undefined, signal = undefined) {
    RESTClient.get('/system/connect/status', {}, function (response) {
      setStatus(response.data)
    }, errorCallback, signal)
  }

  getConfiguration(setConfiguration) {
    RESTClient.get('/system/connect/configuration', {}, function (response) {
      setConfiguration(response.data)
    })
  }

  updateConfiguration(newConfig, successCallback, errorCallback) {
    RESTClient.put('/system/connect/configuration', { change: newConfig }, successCallback, errorCallback)
  }

}