import RESTClient from '../util/RESTClient'

class IntegrationsService {

  getSmtpConfiguration(setConfiguration) {
    RESTClient.get('/system/integrations/smtp/configuration', {}, function(response) {
      setConfiguration(response.data);
    })
  }

  updateSmtpConfiguration(newConfig, successCallback, errorCallback) {
    RESTClient.put('/system/integrations/smtp/configuration', { change: newConfig }, successCallback, errorCallback)
  }

  sendSmtpTestEmail(recipient, successCallback, errorCallback) {
    RESTClient.post('/system/integrations/smtp/test', { recipient: recipient }, successCallback, errorCallback)
  }

}

export default IntegrationsService
