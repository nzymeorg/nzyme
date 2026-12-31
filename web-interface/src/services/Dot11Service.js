import RESTClient from '../util/RESTClient'
import {requestFilters} from "../components/shared/filtering/FilterTree";

class Dot11Service {

  findAllSSIDNames(setSSIDs, organizationId, tenantId) {
    RESTClient.get("/dot11/networks/ssids/names", { organization_id: organizationId, tenant_id: tenantId }, function (response) {
      setSSIDs(response.data)
    })
  }

  findBSSID(bssid, taps, successCallback, errorCallback = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/show/" + bssid, { taps: tapsList },
        successCallback, errorCallback)
  }

  getBSSIDAdvertisementHistogram(bssid, timeRange, taps, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/show/" + bssid + "/advertisements/histogram",
        { time_range: timeRange, taps: tapsList }, function (response) {
          setHistogram(response.data);
        })
  }

  getBSSIDActiveChannelHistogram(bssid, timeRange, taps, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/show/" + bssid + "/frequencies/histogram",
        { time_range: timeRange, taps: tapsList }, function (response) {
          setHistogram(response.data);
        })
  }

  getBSSIDSignalWaterfall(bssid, frequency, timeRange, taps, setWaterfall, errorCallback = undefined, signal = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/show/" + bssid + "/signal/waterfall",
        { frequency: frequency, time_range: timeRange, taps: tapsList }, function (response) {
          setWaterfall(response.data);
        }, errorCallback, signal)
  }

  findAllBSSIDs(timeRange, filters, orderColumn, orderDirection, limit, offset, taps, setBSSIDs) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids", { time_range: timeRange, limit: limit, offset: offset, order_column: orderColumn, order_direction: orderDirection, filters: filters, taps: tapsList },
        function (response) {
          setBSSIDs(response.data)
    })
  }

  findBSSIDFingerprintDistribution(timeRange, filters, resolution, orderColumn, orderDirection, limit, taps, successCallback, errorCallback, signal = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/fingerprints/histogram", { time_range: timeRange, filters: filters, resolution: resolution, order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: 0, taps: tapsList },
        (response) => successCallback(response.data), errorCallback, signal)
  }

  findSSIDsOfBSSID(bssid, timeRange, taps, successCallback) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/show/" + bssid + "/ssids", { time_range: timeRange, taps: tapsList },
        function (response) {
          successCallback(response.data.ssids);
    })
  }

  findFingerprintsOfBSSID(bssid, timeRange, taps, successCallback, errorCallback, signal = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/show/" + bssid + "/fingerprints", { time_range: timeRange, taps: tapsList },
        (response) => successCallback(response.data), errorCallback, signal)
  }

  findFingerprintsOfSSID(bssid, ssid, timeRange, taps, successCallback, errorCallback, signal = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/show/" + bssid + "/ssids/show/" + encodeURIComponent(ssid) + "/fingerprints",
        { time_range: timeRange, taps: tapsList }, (response) => successCallback(response.data), errorCallback, signal)
  }

  findFingerprint(fingerprint, taps, successCallback, errorCallback, signal = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/fingerprints/show/" + fingerprint, { taps: tapsList },
        (response) => successCallback(response.data), errorCallback, signal)
  }

  compareFingerprints(left, right, taps, successCallback, errorCallback, signal = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/fingerprints/compare", { left: left, right: right, taps: tapsList },
        (response) => successCallback(response.data), errorCallback, signal)
  }

  compareFingerprintsOfAlert(alertUUID, successCallback, errorCallback, signal = undefined) {
    RESTClient.get("/alerts/show/" + alertUUID + "/dot11/fingerprints/comparison", {},
        (response) => successCallback(response.data), errorCallback, signal)
  }

  findSiblingsOfBSSID(bssid, timeRange, withoutSsidOnly, taps, successCallback, errorCallback) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/show/" + bssid + "/siblings",
        { time_range: timeRange, without_ssid_only: withoutSsidOnly, taps: tapsList },
        (response) => successCallback(response.data), errorCallback)
  }

  getBSSIDAndSSIDHistogram(timeRange, filters, taps, setBSSIDAndSSIDHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/histogram", { time_range: timeRange, filters: filters, taps: tapsList },
        function (response) {
          setBSSIDAndSSIDHistogram(response.data)
    })
  }

  findSSIDOfBSSID(bssid, ssid, timeRange, taps, successCallback, errorCallback = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/show/" + bssid + "/ssids/show/" + encodeURIComponent(ssid),
        { time_range: timeRange, taps: tapsList }, successCallback, errorCallback)
  }

  getSSIDOfBSSIDAdvertisementHistogram(bssid, ssid, timeRange, taps, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/show/" + bssid + "/ssids/show/" + encodeURIComponent(ssid) + "/advertisements/histogram",
        { time_range: timeRange, taps: tapsList }, function (response) {
          setHistogram(response.data);
    })
  }

  getSSIDOfBSSIDActiveChannelHistogram(bssid, ssid, timeRange, taps, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/show/" + bssid + "/ssids/show/" + encodeURIComponent(ssid) + "/frequencies/histogram",
        { time_range: timeRange, taps: tapsList }, function (response) {
          setHistogram(response.data);
    })
  }

  getSSIDOfBSSIDSignalWaterfall(bssid, ssid, frequency, timeRange, taps, setWaterfall, monitoredNetwork = undefined,
                                errorCallback = undefined, signal = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/networks/bssids/show/" + bssid + "/ssids/show/" + encodeURIComponent(ssid) + "/frequencies/show/" + frequency + "/signal/waterfall",
        { time_range: timeRange, taps: tapsList, monitored_network: monitoredNetwork ? monitoredNetwork : undefined },
        function (response) {
          setWaterfall(response.data);
    }, errorCallback, signal)
  }

  findConnectedClients(timeRange, filters, orderColumn, orderDirection, taps, setClients, limit, offset) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/clients/connected",
        { time_range: timeRange, taps: tapsList, filters: filters, order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        function (response) {
          setClients(response.data);
        })
  }

  findDisconnectedClients(timeRange, filters, orderColumn, orderDirection, skipRandomized, taps, setClients, limit, offset) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/clients/disconnected",
        { skip_randomized: skipRandomized, time_range: timeRange, filters: filters, taps: tapsList, order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        function (response) {
          setClients(response.data);
        })
  }

  getConnectedClientsHistogram(timeRange, filters, taps, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/clients/connected/histogram", { time_range: timeRange, filters: filters, taps: tapsList },
        function (response) { setHistogram(response.data); })
  }

  getDisconnectedClientsHistogram(timeRange, filters, skipRandomized, taps, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/clients/disconnected/histogram",
        { skip_randomized: skipRandomized, time_range: timeRange, filters: filters, taps: tapsList },
        function (response) { setHistogram(response.data); })
  }

  findMergedConnectedOrDisconnectedClient(clientMac, taps, setClient) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/clients/show/" + clientMac, { taps: tapsList }, function (response) {
      setClient(response.data);
    })
  }

  getClientFrameCountHistogram(clientMac, timeRange, taps, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get(`/dot11/clients/show/${clientMac}/histogram/frames`,
        { taps: tapsList, time_range: timeRange },
        (response) => {
          setHistogram(response.data);
        })
  }

  getClientConnectedSignalStrengthHistogram(clientMac, timeRange, taps, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get(`/dot11/clients/show/${clientMac}/histogram/signal/connected`,
        { taps: tapsList, time_range: timeRange },
        (response) => {
      setHistogram(response.data);
    })
  }

  getClientDisconnectedSignalStrengthHistogram(clientMac, timeRange, taps, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get(`/dot11/clients/show/${clientMac}/histogram/signal/disconnected`,
        { taps: tapsList, time_range: timeRange },
        (response) => {
          setHistogram(response.data);
        })
  }

  findAllMonitoredSSIDs(organizationId, tenantId, setMonitoredSSIDs) {
    RESTClient.get("/dot11/monitoring/ssids", { organization_id: organizationId, tenant_id: tenantId}, function (response) {
      setMonitoredSSIDs(response.data.ssids);
    })
  }

  findMonitoredSSID(uuid, setMonitoredSSID, successCallback, errorCallback = undefined) {
    RESTClient.get("/dot11/monitoring/ssids/show/" + uuid, {}, function (response) {
      setMonitoredSSID(response.data);
      successCallback();
    }, errorCallback)
  }

  createMonitoredSSID(ssid, organizationId, tenantId, successCallback, errorCallback) {
    RESTClient.post("/dot11/monitoring/ssids",
        {ssid: ssid, tenant_id: tenantId, organization_id: organizationId}, successCallback, errorCallback);
  }

  deleteMonitoredSSID(uuid, successCallback) {
    RESTClient.delete("/dot11/monitoring/ssids/show/" + uuid, successCallback);
  }

  createMonitoredBSSID(ssidUUID, bssid, successCallback, errorCallback) {
    RESTClient.post("/dot11/monitoring/ssids/show/" + ssidUUID + "/bssids",
        {bssid: bssid}, successCallback, errorCallback);
  }

  deleteMonitoredBSSID(ssidUUID, bssidUUID, successCallback) {
    RESTClient.delete("/dot11/monitoring/ssids/show/" + ssidUUID + "/bssids/show/" + bssidUUID, successCallback);
  }

  deleteAllMonitoredBSSIDs(ssidUUID, successCallback) {
    RESTClient.delete("/dot11/monitoring/ssids/show/" + ssidUUID + "/bssids", successCallback);
  }

  createMonitoredBSSIDFingerprint(ssidUUID, bssidUUID, fingerprint, inBeacons, inProbeResponses, successCallback, errorCallback) {
    RESTClient.post("/dot11/monitoring/ssids/show/" + ssidUUID + "/bssids/show/" + bssidUUID + "/fingerprints",
        {fingerprint: fingerprint, in_beacons: inBeacons, in_probe_responses: inProbeResponses},
        successCallback, errorCallback);
  }

  setMonitoredBSSIDFingerprintResolution(ssidUUID, bssidUUIDs, resolution, successCallback, errorCallback) {
    RESTClient.put("/dot11/monitoring/ssids/show/" + ssidUUID + "/bssids/fingerprint-resolution",
        {bssids: bssidUUIDs, resolution: resolution}, successCallback, errorCallback);
  }

  deleteMonitoredBSSIDFingerprint(ssidUUID, bssidUUID, fingerprintUUID, successCallback) {
    RESTClient.delete("/dot11/monitoring/ssids/show/" + ssidUUID + "/bssids/show/" + bssidUUID + "/fingerprints/show/" + fingerprintUUID, successCallback);
  }

  createMonitoredChannel(ssidUUID, frequency, successCallback, errorCallback) {
    RESTClient.post("/dot11/monitoring/ssids/show/" + ssidUUID + "/channels",
        {frequency: frequency}, successCallback, errorCallback);
  }

  deleteMonitoredChannel(ssidUUID, channelUUID, successCallback) {
    RESTClient.delete("/dot11/monitoring/ssids/show/" + ssidUUID + "/channels/show/" + channelUUID, successCallback);
  }

  createMonitoredCountry(ssidUUID, countryCode, successCallback, errorCallback) {
    RESTClient.post("/dot11/monitoring/ssids/show/" + ssidUUID + "/countries",
        {country_code: countryCode}, successCallback, errorCallback);
  }

  deleteMonitoredCountry(ssidUUID, countryUUID, successCallback) {
    RESTClient.delete("/dot11/monitoring/ssids/show/" + ssidUUID + "/countries/show/" + countryUUID, successCallback);
  }

  createMonitoredSecuritySuite(ssidUUID, suite, successCallback, errorCallback) {
    RESTClient.post("/dot11/monitoring/ssids/show/" + ssidUUID + "/securitysuites",
        {suite: suite}, successCallback, errorCallback);
  }

  deleteMonitoredSecuritySuite(ssidUUID, suiteUUID, successCallback) {
    RESTClient.delete("/dot11/monitoring/ssids/show/" + ssidUUID + "/securitysuites/show/" + suiteUUID, successCallback);
  }

  enableMonitoredNetwork(ssidUUID, successCallback, errorCallback) {
    RESTClient.put("/dot11/monitoring/ssids/show/" + ssidUUID + "/enable", {}, successCallback, errorCallback);
  }

  disableMonitoredNetwork(ssidUUID, successCallback, errorCallback) {
    RESTClient.put("/dot11/monitoring/ssids/show/" + ssidUUID + "/disable", {}, successCallback, errorCallback);
  }

  setMonitoredNetworkAlertEnabledStatus(ssidUUID, alert, status, successCallback) {
    RESTClient.put("/dot11/monitoring/ssids/show/" + ssidUUID + "/alertenabledstatus/" + alert + "/set/" + status,
        {}, successCallback);
  }

  getMonitoredNetworkImportData(ssidUUID, setImportData) {
      RESTClient.get("/dot11/monitoring/ssids/show/" + ssidUUID + "/import/data", {}, function (response) {
        setImportData(response.data);
      })
  }

  writeMonitoredNetworkImportData(ssidUUID, bssids, channels, securitySuites, countryCodes, successCallback, errorCallback = undefined) {
    RESTClient.post("/dot11/monitoring/ssids/show/" + ssidUUID + "/import/data",
        {bssids: bssids, channels: channels, security_suites: securitySuites, country_codes: countryCodes},
        successCallback, errorCallback);
  }

  findDeviceDefinitions(filters, orderColumn, orderDirection, limit, offset, setDefinitions, onError = undefined,
                        signal = undefined) {
    RESTClient.get("/dot11/devices/definitions",
        { filters: filters, order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        (response) => setDefinitions(response.data), onError, signal)
  }

  findDeviceDefinition(id, setDefinition, onError = undefined, signal = undefined) {
    RESTClient.get("/dot11/devices/definitions/show/" + encodeURIComponent(id), {},
        (response) => setDefinition(response.data), onError, signal)
  }

  findBssidsOfDeviceDefinition(id, timeRange, taps, orderColumn, orderDirection, limit, offset, setBssids,
                               onError = undefined, signal = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/devices/definitions/show/" + encodeURIComponent(id) + "/bssids",
        { time_range: timeRange, taps: tapsList, order_column: orderColumn, order_direction: orderDirection,
          limit: limit, offset: offset },
        (response) => setBssids(response.data), onError, signal)
  }

  findRecognizedDevicesOfBssid(bssid, timeRange, taps, setDevices, onError = undefined, signal = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/devices/bssids/show/" + encodeURIComponent(bssid),
        { time_range: timeRange, taps: tapsList }, (response) => setDevices(response.data), onError, signal)
  }

  findDeviceExclusions(organizationId, tenantId, filters, orderColumn, orderDirection, limit, offset, setExclusions,
                       onError = undefined, signal = undefined) {
    RESTClient.get("/dot11/devices/exclusions",
        { organization_id: organizationId, tenant_id: tenantId, filters: filters, order_column: orderColumn,
          order_direction: orderDirection, limit: limit, offset: offset },
        (response) => setExclusions(response.data), onError, signal)
  }

  findDeviceExclusion(uuid, organizationId, tenantId, setExclusion, onError = undefined, signal = undefined) {
    RESTClient.get(`/dot11/devices/exclusions/show/${uuid}`,
        { organization_id: organizationId, tenant_id: tenantId },
        (response) => setExclusion(response.data), onError, signal)
  }

  previewDeviceExclusion(organizationId, tenantId, exclusion, exceptUuid, setImpact, errorCallback) {
    RESTClient.post(`/dot11/devices/exclusions/organization/${organizationId}/tenant/${tenantId}/preview`
        + (exceptUuid ? `?except=${exceptUuid}` : ""), exclusion, (response) => setImpact(response.data), errorCallback)
  }

  createDeviceExclusion(organizationId, tenantId, exclusion, successCallback, errorCallback) {
    RESTClient.post(`/dot11/devices/exclusions/organization/${organizationId}/tenant/${tenantId}`,
        exclusion, successCallback, errorCallback)
  }

  updateDeviceExclusion(uuid, organizationId, tenantId, exclusion, successCallback, errorCallback) {
    RESTClient.put(`/dot11/devices/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}`,
        exclusion, successCallback, errorCallback)
  }

  setDeviceExclusionEnabled(uuid, organizationId, tenantId, enabled, successCallback, errorCallback = undefined) {
    RESTClient.put(`/dot11/devices/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}/enabled/${enabled}`,
        {}, successCallback, errorCallback)
  }

  applyDeviceExclusion(uuid, organizationId, tenantId, successCallback, errorCallback) {
    RESTClient.post(`/dot11/devices/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}/apply`,
        {}, successCallback, errorCallback);
  }

  deleteDeviceExclusion(uuid, organizationId, tenantId, successCallback) {
    RESTClient.delete(`/dot11/devices/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}`,
        successCallback)
  }

  findBanditDefinitions(organizationId, tenantId, filters, orderColumn, orderDirection, limit, offset, setBandits,
                        onError = undefined, signal = undefined) {
    RESTClient.get("/dot11/bandits/definitions",
        { organization_id: organizationId, tenant_id: tenantId, filters: filters, order_column: orderColumn,
          order_direction: orderDirection, limit: limit, offset: offset },
        (response) => setBandits(response.data), onError, signal)
  }

  findConnectBandit(id, organizationId, tenantId, setBandit, onError = undefined, signal = undefined) {
    RESTClient.get("/dot11/bandits/connect/show/" + encodeURIComponent(id),
        { organization_id: organizationId, tenant_id: tenantId },
        (response) => setBandit(response.data), onError, signal)
  }

  setBanditEnabled(source, id, organizationId, tenantId, enabled, successCallback, errorCallback = undefined) {
    RESTClient.put(`/dot11/bandits/organization/${organizationId}/tenant/${tenantId}/definitions/${source}/`
        + `${encodeURIComponent(id)}/enabled/${enabled}`, {}, successCallback, errorCallback)
  }

  findBanditRuleOptions(setOptions, onError = undefined, signal = undefined) {
    RESTClient.get("/dot11/bandits/rules/options", {}, (response) => setOptions(response.data), onError, signal)
  }

  findCustomBandit(banditId, setBandit, onError = undefined, signal = undefined) {
    RESTClient.get("/dot11/bandits/custom/show/" + banditId, {}, (response) => setBandit(response.data), onError,
        signal)
  }

  createCustomBandit(organizationUUID, tenantUUID, bandit, successCallback, errorCallback) {
    RESTClient.post("/dot11/bandits/custom",
        { organization_id: organizationUUID, tenant_id: tenantUUID, ...bandit }, successCallback, errorCallback);
  }

  editCustomBandit(banditUUID, bandit, successCallback, errorCallback) {
    RESTClient.put("/dot11/bandits/custom/show/" + banditUUID, bandit, successCallback, errorCallback);
  }

  deleteCustomBandit(banditUUID, successCallback) {
    RESTClient.delete("/dot11/bandits/custom/show/" + banditUUID, successCallback);
  }

  getBanditsConfiguration(organizationId, tenantId, setConfiguration, onError = undefined, signal = undefined) {
    RESTClient.get(`/dot11/bandits/organization/${organizationId}/tenant/${tenantId}/configuration`, {},
        (response) => setConfiguration(response.data), onError, signal)
  }

  updateBanditsConfiguration(newConfig, organizationId, tenantId, successCallback, errorCallback) {
    RESTClient.put(`/dot11/bandits/organization/${organizationId}/tenant/${tenantId}/configuration`,
        { change: newConfig }, successCallback, errorCallback)
  }

  findBanditDetections(organizationId, tenantId, timeRange, filters, taps, orderColumn, orderDirection, limit, offset,
                       setDetections, onError = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/bandits/detections",
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, taps: tapsList,
          order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        (response) => setDetections(response.data), onError)
  }

  getBanditDetectionsHistogram(organizationId, tenantId, timeRange, filters, taps, setHistogram,
                               onError = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/bandits/detections/histogram",
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, taps: tapsList },
        (response) => setHistogram(response.data), onError)
  }

  findBanditDetection(uuid, organizationId, tenantId, setDetection, onError = undefined, signal = undefined) {
    RESTClient.get(`/dot11/bandits/detections/show/${uuid}`,
        { organization_id: organizationId, tenant_id: tenantId },
        (response) => setDetection(response.data), onError, signal)
  }

  findBanditDetectionLocation(uuid, organizationId, tenantId, sender, timeRange, setResult, setErrorMessage) {
    const parameters = { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange };
    if (sender) {
      parameters.sender = sender;
    }

    RESTClient.get(`/dot11/bandits/detections/show/${uuid}/location`,
        parameters,
        (response) => {
          setErrorMessage(null);
          setResult(response.data)
        }, (error) => {
          if (error.response && [400, 503].includes(error.response.status) && error.response.data && error.response.data.message) {
            setErrorMessage(error.response.data.message);
          } else if (error.response && error.response.status === 422) {
            setErrorMessage("The location took too long to calculate. Select a shorter time range.");
          } else if (error.response && error.response.status === 404 && sender) {
            setErrorMessage("The selected sender is no longer listed. Refresh the page.");
          } else {
            setErrorMessage("Unexpected error.");
          }
        })
  }

  deleteBanditDetection(uuid, organizationId, tenantId, successCallback) {
    RESTClient.delete(`/dot11/bandits/detections/organization/${organizationId}/tenant/${tenantId}/show/${uuid}`,
        successCallback)
  }

  deleteBanditDetections(uuids, organizationId, tenantId, onDeleted) {
    RESTClient.put(`/dot11/bandits/detections/organization/${organizationId}/tenant/${tenantId}/many/delete`,
        {uuids: uuids}, (response) => onDeleted(response.data.deleted))
  }

  deleteFilteredBanditDetections(organizationId, tenantId, timeRange, filters, taps, onDeleted) {
    RESTClient.put(`/dot11/bandits/detections/organization/${organizationId}/tenant/${tenantId}/filtered/delete?`
        + this.filteredQuery(timeRange, filters, taps), {}, (response) => onDeleted(response.data.deleted))
  }

  findBanditExclusions(organizationId, tenantId, filters, orderColumn, orderDirection, limit, offset, setExclusions,
                       onError = undefined) {
    RESTClient.get("/dot11/bandits/exclusions",
        { organization_id: organizationId, tenant_id: tenantId, filters: filters, order_column: orderColumn,
          order_direction: orderDirection, limit: limit, offset: offset },
        (response) => setExclusions(response.data), onError)
  }

  findBanditExclusion(uuid, organizationId, tenantId, setExclusion, onError = undefined, signal = undefined) {
    RESTClient.get(`/dot11/bandits/exclusions/show/${uuid}`,
        { organization_id: organizationId, tenant_id: tenantId },
        (response) => setExclusion(response.data), onError, signal)
  }

  createBanditExclusion(organizationId, tenantId, exclusion, successCallback, errorCallback) {
    RESTClient.post(`/dot11/bandits/exclusions/organization/${organizationId}/tenant/${tenantId}`,
        exclusion, successCallback, errorCallback)
  }

  updateBanditExclusion(uuid, organizationId, tenantId, exclusion, successCallback, errorCallback) {
    RESTClient.put(`/dot11/bandits/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}`,
        exclusion, successCallback, errorCallback)
  }

  setBanditExclusionEnabled(uuid, organizationId, tenantId, enabled, successCallback, errorCallback = undefined) {
    RESTClient.put(`/dot11/bandits/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}/enabled/${enabled}`,
        {}, successCallback, errorCallback)
  }

  applyBanditExclusion(uuid, organizationId, tenantId, successCallback, errorCallback) {
    RESTClient.post(`/dot11/bandits/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}/apply`,
        {}, successCallback, errorCallback);
  }

  deleteBanditExclusion(uuid, organizationId, tenantId, successCallback) {
    RESTClient.delete(`/dot11/bandits/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}`,
        successCallback)
  }

  getDiscoHistogram(timeRange, filters, taps, bssids, monitoredNetworkId, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)
    const bssidList = bssids ? bssids.join(",") : null
    const monitoredNetworkIdParam = monitoredNetworkId ? monitoredNetworkId : null;

    RESTClient.get("/dot11/disco/histogram",
        { time_range: timeRange, filters: filters, taps: tapsList, bssids: bssidList, monitored_network_id: monitoredNetworkIdParam },
        function (response) {
          setHistogram(response.data)
    })
  }

  findDiscoFrames(organizationId, tenantId, timeRange, filters, taps, bssids, orderColumn, orderDirection, limit, offset, setFrames) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)
    const bssidList = bssids ? bssids.join(",") : null

    RESTClient.get("/dot11/disco/frames",
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, taps: tapsList,
          bssids: bssidList, order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        function (response) {
          setFrames(response.data)
        })
  }

  findDiscoAnomalies(organizationId, tenantId, timeRange, filters, taps, orderColumn, orderDirection, limit, offset, setAnomalies) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/disco/anomalies",
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, taps: tapsList,
          order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        (response) => setAnomalies(response.data))
  }

  getDiscoAnomaliesHistogram(timeRange, filters, taps, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/disco/anomalies/histogram", { time_range: timeRange, filters: filters, taps: tapsList },
        (response) => setHistogram(response.data))
  }

  findDiscoAnomaly(uuid, organizationId, tenantId, setAnomaly, onError = undefined) {
    RESTClient.get(`/dot11/disco/anomalies/show/${uuid}`, { organization_id: organizationId, tenant_id: tenantId },
        (response) => setAnomaly(response.data), onError)
  }

  deleteDiscoAnomaly(uuid, organizationId, tenantId, successCallback) {
    RESTClient.delete(`/dot11/disco/anomalies/organization/${organizationId}/tenant/${tenantId}/show/${uuid}`,
        successCallback)
  }

  deleteDiscoAnomalies(uuids, organizationId, tenantId, successCallback) {
    RESTClient.put(`/dot11/disco/anomalies/organization/${organizationId}/tenant/${tenantId}/many/delete`,
        {uuids: uuids}, successCallback)
  }

  deleteFilteredDiscoAnomalies(organizationId, tenantId, timeRange, filters, taps, successCallback) {
    RESTClient.put(`/dot11/disco/anomalies/organization/${organizationId}/tenant/${tenantId}/filtered/delete?`
        + this.filteredQuery(timeRange, filters, taps), {}, successCallback)
  }

  findAdvertisementAnomalies(organizationId, tenantId, timeRange, filters, taps, bssids, orderColumn, orderDirection, limit, offset, setAnomalies) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)
    const bssidList = bssids ? bssids.join(",") : null

    RESTClient.get("/dot11/advertisements/anomalies",
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, taps: tapsList,
          bssids: bssidList, order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        (response) => setAnomalies(response.data))
  }

  getAdvertisementAnomaliesHistogram(timeRange, filters, taps, bssids, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)
    const bssidList = bssids ? bssids.join(",") : null

    RESTClient.get("/dot11/advertisements/anomalies/histogram",
        { time_range: timeRange, filters: filters, taps: tapsList, bssids: bssidList },
        (response) => setHistogram(response.data))
  }

  findAdvertisementAnomaly(uuid, organizationId, tenantId, setAnomaly, onError = undefined, signal = undefined) {
    RESTClient.get(`/dot11/advertisements/anomalies/show/${uuid}`,
        { organization_id: organizationId, tenant_id: tenantId },
        (response) => setAnomaly(response.data), onError, signal)
  }

  findAdvertisementAnomalySsids(uuid, organizationId, tenantId, limit, offset, setSsids, onError = undefined,
                                signal = undefined) {
    RESTClient.get(`/dot11/advertisements/anomalies/show/${uuid}/ssids`,
        { organization_id: organizationId, tenant_id: tenantId, limit: limit, offset: offset },
        (response) => setSsids(response.data), onError, signal)
  }

  findAdvertisementAnomalyClients(uuid, organizationId, tenantId, limit, offset, setClients, onError = undefined,
                                  signal = undefined) {
    RESTClient.get(`/dot11/advertisements/anomalies/show/${uuid}/clients`,
        { organization_id: organizationId, tenant_id: tenantId, limit: limit, offset: offset },
        (response) => setClients(response.data), onError, signal)
  }

  deleteAdvertisementAnomaly(uuid, organizationId, tenantId, successCallback) {
    RESTClient.delete(`/dot11/advertisements/anomalies/organization/${organizationId}/tenant/${tenantId}/show/${uuid}`,
        successCallback)
  }

  deleteAdvertisementAnomalies(uuids, organizationId, tenantId, onDeleted) {
    RESTClient.put(`/dot11/advertisements/anomalies/organization/${organizationId}/tenant/${tenantId}/many/delete`,
        {uuids: uuids}, (response) => onDeleted(response.data.deleted))
  }

  deleteFilteredAdvertisementAnomalies(organizationId, tenantId, timeRange, filters, taps, onDeleted) {
    RESTClient.put(`/dot11/advertisements/anomalies/organization/${organizationId}/tenant/${tenantId}/filtered/delete?`
        + this.filteredQuery(timeRange, filters, taps), {}, (response) => onDeleted(response.data.deleted))
  }

  getAdvertisementDetectionConfiguration(organizationId, tenantId, setConfiguration, onError = undefined,
                                         signal = undefined) {
    RESTClient.get(`/dot11/advertisements/anomalies/organization/${organizationId}/tenant/${tenantId}/configuration`, {},
        (response) => setConfiguration(response.data), onError, signal)
  }

  updateAdvertisementDetectionConfiguration(newConfig, organizationId, tenantId, successCallback, errorCallback) {
    RESTClient.put(`/dot11/advertisements/anomalies/organization/${organizationId}/tenant/${tenantId}/configuration`,
        {change: newConfig}, successCallback, errorCallback)
  }

  findAdvertisementExclusions(organizationId, tenantId, filters, orderColumn, orderDirection, limit, offset,
                              setExclusions) {
    RESTClient.get("/dot11/advertisements/exclusions",
        { organization_id: organizationId, tenant_id: tenantId, filters: filters, order_column: orderColumn,
          order_direction: orderDirection, limit: limit, offset: offset },
        (response) => setExclusions(response.data))
  }

  findAdvertisementExclusion(uuid, organizationId, tenantId, setExclusion, onError = undefined, signal = undefined) {
    RESTClient.get(`/dot11/advertisements/exclusions/show/${uuid}`,
        { organization_id: organizationId, tenant_id: tenantId },
        (response) => setExclusion(response.data), onError, signal)
  }

  previewAdvertisementExclusion(organizationId, tenantId, exclusion, exceptUuid, setImpact, errorCallback) {
    RESTClient.post(`/dot11/advertisements/exclusions/organization/${organizationId}/tenant/${tenantId}/preview`
        + (exceptUuid ? `?except=${exceptUuid}` : ""), exclusion, (response) => setImpact(response.data), errorCallback)
  }

  createAdvertisementExclusion(organizationId, tenantId, exclusion, successCallback, errorCallback) {
    RESTClient.post(`/dot11/advertisements/exclusions/organization/${organizationId}/tenant/${tenantId}`,
        exclusion, successCallback, errorCallback)
  }

  updateAdvertisementExclusion(uuid, organizationId, tenantId, exclusion, successCallback, errorCallback) {
    RESTClient.put(`/dot11/advertisements/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}`,
        exclusion, successCallback, errorCallback)
  }

  setAdvertisementExclusionEnabled(uuid, organizationId, tenantId, enabled, successCallback, errorCallback = undefined) {
    RESTClient.put(`/dot11/advertisements/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}/enabled/${enabled}`,
        {}, successCallback, errorCallback)
  }

  applyAdvertisementExclusion(uuid, organizationId, tenantId, successCallback, errorCallback) {
    RESTClient.post(`/dot11/advertisements/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}/apply`,
        {}, successCallback, errorCallback);
  }

  deleteAdvertisementExclusion(uuid, organizationId, tenantId, successCallback) {
    RESTClient.delete(`/dot11/advertisements/exclusions/organization/${organizationId}/tenant/${tenantId}/show/${uuid}`,
        successCallback)
  }

  deleteChannelSwitches(ids, organizationId, tenantId, successCallback) {
    RESTClient.put(`/dot11/channelswitches/announcements/organization/${organizationId}/tenant/${tenantId}/many/delete`,
        {ids: ids}, successCallback)
  }

  deleteFilteredChannelSwitches(organizationId, tenantId, timeRange, filters, taps, anomaliesOnly, successCallback) {
    RESTClient.put(`/dot11/channelswitches/announcements/organization/${organizationId}/tenant/${tenantId}/filtered/delete?`
        + this.filteredQuery(timeRange, filters, taps) + (anomaliesOnly ? "&anomalies_only=true" : ""), {},
        successCallback)
  }

  deleteChannelSwitch(id, organizationId, tenantId, successCallback) {
    RESTClient.delete(`/dot11/channelswitches/announcements/organization/${organizationId}/tenant/${tenantId}/show/${id}`,
        successCallback)
  }

  findChannelSwitch(id, organizationId, tenantId, setAnnouncement, onError = undefined) {
    RESTClient.get(`/dot11/channelswitches/announcements/show/${id}`,
        { organization_id: organizationId, tenant_id: tenantId },
        (response) => setAnnouncement(response.data), onError)
  }

  findChannelSwitchAnomalies(organizationId, tenantId, timeRange, filters, taps, orderColumn, orderDirection, limit, offset, setAnomalies) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/channelswitches/anomalies",
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, taps: tapsList,
          order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        (response) => setAnomalies(response.data))
  }

  getChannelSwitchAnomaliesHistogram(organizationId, tenantId, timeRange, filters, taps, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/channelswitches/anomalies/histogram",
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, taps: tapsList },
        (response) => setHistogram(response.data))
  }

  filteredQuery(timeRange, filters, taps) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    const params = new URLSearchParams()
    params.set("time_range", JSON.stringify(timeRange))
    if (filters) {
      params.set("filters", JSON.stringify(requestFilters(filters)))
    }
    if (tapsList) {
      params.set("taps", tapsList)
    }

    return params.toString()
  }

  findDiscoAnomalyConnectionFrames(uuid, organizationId, tenantId, limit, offset, setFrames, onError = undefined) {
    RESTClient.get(`/dot11/disco/anomalies/show/${uuid}/frames/connection`,
        { organization_id: organizationId, tenant_id: tenantId, limit: limit, offset: offset },
        (response) => setFrames(response.data), onError)
  }

  getFrameSignalAnalysis(path, organizationId, tenantId, timeRange, filters, taps, limit, offset, setAnalysis, onError = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get(path,
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, taps: tapsList,
          limit: limit, offset: offset },
        (response) => setAnalysis(response.data), onError)
  }

  getFrameSignalCharts(path, organizationId, tenantId, timeRange, filters, taps, selection, setCharts, onError = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get(path + "/charts",
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, taps: tapsList,
          charts: selection ? selection.join(",") : null },
        (response) => setCharts(response.data), onError)
  }

  findFrameSignalTransmitters(path, organizationId, tenantId, timeRange, taps, limit, offset, setTransmitters, onError = undefined) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get(path + "/transmitters",
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, taps: tapsList, limit: limit, offset: offset },
        (response) => setTransmitters(response.data), onError)
  }

  getDiscoAnomalyDetectionConfiguration(organizationId, tenantId, setConfiguration) {
    RESTClient.get(`/dot11/disco/anomalies/organization/${organizationId}/tenant/${tenantId}/configuration`, {},
        (response) => setConfiguration(response.data))
  }

  updateDiscoAnomalyDetectionConfiguration(newConfig, organizationId, tenantId, successCallback, errorCallback) {
    RESTClient.put(`/dot11/disco/anomalies/organization/${organizationId}/tenant/${tenantId}/configuration`,
        {change: newConfig}, successCallback, errorCallback)
  }

  getChannelSwitchAlertConfiguration(organizationId, tenantId, setConfiguration) {
    RESTClient.get(`/dot11/channelswitches/organization/${organizationId}/tenant/${tenantId}/configuration`, {},
        (response) => setConfiguration(response.data))
  }

  updateChannelSwitchAlertConfiguration(newConfig, organizationId, tenantId, successCallback, errorCallback) {
    RESTClient.put(`/dot11/channelswitches/organization/${organizationId}/tenant/${tenantId}/configuration`,
        {change: newConfig}, successCallback, errorCallback)
  }

  getDiscoMacHistogram(histogramType, organizationId, tenantId, timeRange, filters, taps, bssids, orderColumn, orderDirection, limit, offset, setData) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)
    const bssidList = bssids ? bssids.join(",") : null

    RESTClient.get("/dot11/disco/histograms/macs/" + histogramType,
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, taps: tapsList,
          bssids: bssidList, order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        function (response) {
          setData(response.data)
        })
  }

  getDiscoPairs(organizationId, tenantId, timeRange, filters, taps, bssids, orderColumn, orderDirection, limit, offset, setData) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)
    const bssidList = bssids ? bssids.join(",") : null

    RESTClient.get("/dot11/disco/histograms/pairs",
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, taps: tapsList,
          bssids: bssidList, order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        function (response) {
          setData(response.data)
        })
  }

  getDiscoReasonCodes(timeRange, filters, taps, bssids, orderColumn, orderDirection, limit, offset, setData) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)
    const bssidList = bssids ? bssids.join(",") : null

    RESTClient.get("/dot11/disco/histograms/reason_codes",
        { time_range: timeRange, filters: filters, taps: tapsList, bssids: bssidList,
          order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        function (response) {
          setData(response.data)
        })
  }

  getDiscoFrequencies(timeRange, filters, taps, bssids, orderColumn, orderDirection, limit, offset, setData) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)
    const bssidList = bssids ? bssids.join(",") : null

    RESTClient.get("/dot11/disco/histograms/frequencies",
        { time_range: timeRange, filters: filters, taps: tapsList, bssids: bssidList,
          order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        function (response) {
          setData(response.data)
        })
  }

  getChannelSwitchFramesHistogram(timeRange, filters, taps, bssids, monitoredNetworkId, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)
    const bssidList = bssids ? bssids.join(",") : null

    RESTClient.get("/dot11/channelswitches/histogram",
        { time_range: timeRange, filters: filters, taps: tapsList, bssids: bssidList,
          monitored_network_id: monitoredNetworkId ? monitoredNetworkId : null },
        function (response) {
          setHistogram(response.data)
        })
  }

  findChannelSwitches(organizationId, tenantId, timeRange, filters, taps, bssids, monitoredNetworkId, orderColumn, orderDirection, limit, offset, setAnnouncements) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)
    const bssidList = bssids ? bssids.join(",") : null

    RESTClient.get("/dot11/channelswitches/announcements",
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, taps: tapsList,
          bssids: bssidList, monitored_network_id: monitoredNetworkId ? monitoredNetworkId : null,
          order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        function (response) {
          setAnnouncements(response.data)
        })
  }

  simulateChannelSwitchMonitor(monitoredNetworkUUID, burstThreshold, timeRange, taps, orderColumn, orderDirection, limit, offset, setAnnouncements) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : null

    RESTClient.get("/dot11/channelswitches/simulation",
        { monitored_network_id: monitoredNetworkUUID, burst_threshold: burstThreshold, time_range: timeRange,
          taps: tapsList, order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        function (response) {
          setAnnouncements(response.data)
        })
  }

  getChannelSwitchMonitorHistogram(monitoredNetworkUUID, timeRange, taps, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : null

    RESTClient.get("/dot11/channelswitches/monitor/histogram",
        { monitored_network_id: monitoredNetworkUUID, time_range: timeRange, taps: tapsList },
        function (response) {
          setHistogram(response.data)
        })
  }

  setChannelSwitchMonitorRuleStatus(monitoredNetworkUUID, rule, status, successCallback) {
    RESTClient.put("/dot11/monitoring/ssids/show/" + monitoredNetworkUUID + "/configuration/channelswitches/rules/"
        + rule + "/set/" + status, {}, successCallback)
  }

  getChannelSwitchMonitorSimulationHistogram(monitoredNetworkUUID, burstThreshold, timeRange, taps, setHistogram) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : null

    RESTClient.get("/dot11/channelswitches/simulation/histogram",
        { monitored_network_id: monitoredNetworkUUID, burst_threshold: burstThreshold, time_range: timeRange,
          taps: tapsList },
        function (response) {
          setHistogram(response.data)
        })
  }

  getChannelSwitchHistogram(histogramType, organizationId, tenantId, timeRange, filters, taps, orderColumn, orderDirection, limit, offset, setData) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/dot11/channelswitches/histograms/" + histogramType,
        { organization_id: organizationId, tenant_id: tenantId, time_range: timeRange, filters: filters, taps: tapsList,
          order_column: orderColumn, order_direction: orderDirection, limit: limit, offset: offset },
        function (response) {
          setData(response.data)
        })
  }

  setChannelSwitchMonitorConfiguration(monitoredNetworkUUID, burstThreshold, successCallback) {
    RESTClient.put("/dot11/monitoring/ssids/show/" + monitoredNetworkUUID + "/configuration/channelswitches",
        {burst_threshold: burstThreshold}, successCallback)
  }

  getDiscoDetectionConfiguration(monitoredNetworkUUID, setConfiguration) {
    RESTClient.get("/dot11/disco/config/detection", {monitored_network_id: monitoredNetworkUUID}, function (response) {
          setConfiguration(response.data);
    })
  }

  setDiscoDetectionConfiguration(methodType, configuration, monitoredNetworkUUID, successCallback) {
    RESTClient.put("/dot11/disco/config/detection",
        {monitored_network_id: monitoredNetworkUUID, method_type: methodType, configuration: configuration}, successCallback);
  }

  simulateDiscoDetectionConfiguration(methodType, configuration, monitoredNetworkUUID, tapId, setAnomalies) {
    RESTClient.post("/dot11/disco/config/detection/simulate",
        {
          monitored_network_id: monitoredNetworkUUID,
          tap_id: tapId,
          method_type: methodType,
          configuration: configuration
        }, function (response) {
      setAnomalies(response.data);
    })
  }

  setSignalTrackMonitorConfiguration(monitoredNetworkUUID, configuration, successCallback) {
    RESTClient.put("/dot11/monitoring/ssids/show/" + monitoredNetworkUUID + "/configuration/signaltracks",
        configuration, successCallback)
  }

  simulateSignalTracks(monitoredNetworkUUID, configuration, successCallback, errorCallback, signal = undefined) {
    RESTClient.get("/dot11/monitoring/ssids/show/" + monitoredNetworkUUID + "/configuration/signaltracks/simulate",
        configuration, successCallback, errorCallback, signal)
  }

  simulateSignalTrackWaterfall(monitoredNetworkUUID, bssid, frequency, tapUuid, configuration, successCallback, errorCallback, signal = undefined) {
    RESTClient.get("/dot11/monitoring/ssids/show/" + monitoredNetworkUUID + "/configuration/signaltracks/simulate/waterfall",
        {...configuration, bssid: bssid, frequency: frequency, tap: tapUuid}, successCallback, errorCallback, signal)
  }

  simulateSimilarSSIDs(monitoredNetworkUUID, threshold, successCallback) {
    RESTClient.get("/dot11/monitoring/ssids/show/" + monitoredNetworkUUID + "/configuration/similarssids/simulate", {threshold: threshold}, successCallback)
  }

  setSimilarSSIDMonitorConfiguration(monitoredNetworkUUID, threshold, successCallback) {
    RESTClient.put("/dot11/monitoring/ssids/show/" + monitoredNetworkUUID + "/configuration/similarssids", {threshold: threshold}, successCallback)
  }

  addAllowedSimilarSSID(monitoredNetworkUUID, ssid, successCallback, errorCallback = undefined) {
    RESTClient.post("/dot11/monitoring/ssids/show/" + monitoredNetworkUUID + "/configuration/similarssids/allowed",
        {ssid: ssid}, successCallback, errorCallback)
  }

  deleteAllowedSimilarSSID(monitoredNetworkUUID, ssid, successCallback) {
    RESTClient.delete("/dot11/monitoring/ssids/show/" + monitoredNetworkUUID
        + "/configuration/similarssids/allowed?ssid=" + encodeURIComponent(ssid), successCallback)
  }

  addRestrictedSSIDSubstring(monitoredNetworkUUID, substring, successCallback) {
    RESTClient.post("/dot11/monitoring/ssids/show/" + monitoredNetworkUUID + "/configuration/restricted-ssid-substrings",
        {substring: substring}, successCallback)
  }

  deleteRestrictedSSIDSubstring(monitoredNetworkUUID, substringUUID, successCallback) {
    RESTClient.delete("/dot11/monitoring/ssids/show/" + monitoredNetworkUUID + "/configuration/restricted-ssid-substrings/show/" + substringUUID,
        successCallback)
  }

  findBSSIDLocation(bssid, locationUuid, floorUuid, timeRange, setResult, setErrorMessage) { // Floor UUID is optional.
    RESTClient.get("/dot11/locations/locate/bssid/" + bssid, { time_range: timeRange, location_uuid: locationUuid, floor_uuid: floorUuid},
        (response) => {
          setErrorMessage(null);
          setResult(response.data)
        }, (error) => {
          if (error.response && [400, 503].includes(error.response.status) && error.response.data && error.response.data.message) {
            setErrorMessage(error.response.data.message);
          } else {
            setErrorMessage("Unexpected error.");
          }
        })
  }

  findClientLocation(mac, locationUuid, floorUuid, timeRange, setResult, setErrorMessage) { // Floor UUID is optional.
    RESTClient.get("/dot11/locations/locate/client/" + mac, { time_range: timeRange, location_uuid: locationUuid, floor_uuid: floorUuid},
        (response) => {
          setErrorMessage(null);
          setResult(response.data)
        }, (error) => {
          if (error.response && [400, 503].includes(error.response.status) && error.response.data && error.response.data.message) {
            setErrorMessage(error.response.data.message);
          } else {
            setErrorMessage("Unexpected error.");
          }
        })
  }

  findAllMonitoredProbeRequests(organizationUUID, tenantUUID, limit, offset, setProbeRequests) {
    RESTClient.get(
        "/dot11/monitoring/proberequests",
        {limit: limit, offset: offset, organization_uuid: organizationUUID, tenant_uuid: tenantUUID},
        (response) => setProbeRequests(response.data)
    )
  }

  findMonitoredProbeRequest(organizationUUID, tenantUUID, uuid, setProbeRequest) {
    RESTClient.get(
        `/dot11/monitoring/proberequests/show/${uuid}`,
        {organization_uuid: organizationUUID, tenant_uuid: tenantUUID},
        (response) => setProbeRequest(response.data)
    )
  }

  createMonitoredProbeRequest(organizationUUID, tenantUUID, ssid, notes, onSuccess) {
    RESTClient.post(
        "/dot11/monitoring/proberequests",
        {organization_id: organizationUUID, tenant_id: tenantUUID, ssid: ssid, notes: notes},
        onSuccess
    )
  }

  updateMonitoredProbeRequest(organizationUUID, tenantUUID, uuid, ssid, notes, onSuccess) {
    RESTClient.put(
        `/dot11/monitoring/proberequests/show/${uuid}`,
        {organization_id: organizationUUID, tenant_id: tenantUUID, ssid: ssid, notes: notes},
        onSuccess
    )
  }

  deleteMonitoredProbeRequest(uuid, onSuccess) {
    RESTClient.delete(`/dot11/monitoring/proberequests/show/${uuid}`, onSuccess)
  }

  getSSIDMonitoringConfiguration(organizationUUID, tenantUUID, setConfiguration) {
    RESTClient.get(
        `/dot11/monitoring/networks/organization/${organizationUUID}/tenant/${tenantUUID}/configuration`,
        {},
        (response) => setConfiguration(response.data)
    )
  }

  updateSSIDMonitoringConfiguration(newConfig, organizationUUID, tenantUUID, successCallback, errorCallback) {
    RESTClient.put(`/dot11/monitoring/networks/organization/${organizationUUID}/tenant/${tenantUUID}/configuration`,
        { change: newConfig }, successCallback, errorCallback)
  }

  findAllKnownNetworks(organizationUUID, tenantUUID, orderColumn, orderDirection, limit, offset, setKnownNetworks, signal = undefined) {
    RESTClient.get(
        `/dot11/monitoring/networks/organization/${organizationUUID}/tenant/${tenantUUID}`,
        {limit: limit, offset: offset, order_column: orderColumn, order_direction: orderDirection},
        (response) => setKnownNetworks(response.data),
        undefined,
        signal
    )
  }

  findAllKnownNetworksByPattern(organizationUUID, tenantUUID, regex, orderColumn, orderDirection, limit, offset, setKnownNetworks, onError) {
    RESTClient.get(
      `/dot11/monitoring/networks/organization/${organizationUUID}/tenant/${tenantUUID}`,
      {regex: regex, limit: limit, offset: offset, order_column: orderColumn, order_direction: orderDirection},
      (response) => setKnownNetworks(response.data), onError
    )
  }

  deleteKnownNetwork(uuid, organizationUUID, tenantUUID, onSuccess) {
    RESTClient.delete(
        `/dot11/monitoring/networks/organization/${organizationUUID}/tenant/${tenantUUID}/show/${uuid}`,
        onSuccess
    )
  }

  // Action is one of approve, revoke, ignore, unignore, delete.
  applyToKnownNetworks(action, uuids, organizationUUID, tenantUUID, onSuccess, onError = undefined) {
    RESTClient.put(
        `/dot11/monitoring/networks/organization/${organizationUUID}/tenant/${tenantUUID}/many/${action}`,
        {uuids: uuids},
        (response) => onSuccess(response.data),
        onError
    )
  }

  deleteAllKnownNetworks(organizationUUID, tenantUUID, onSuccess) {
    RESTClient.delete(
        `/dot11/monitoring/networks/organization/${organizationUUID}/tenant/${tenantUUID}`,
        onSuccess
    )
  }

  approveAllKnownNetworks(organizationUUID, tenantUUID, onSuccess) {
    RESTClient.put(
      `/dot11/monitoring/networks/organization/${organizationUUID}/tenant/${tenantUUID}/approve`,
      {},
      onSuccess
    )
  }

  approveAllKnownNetworksByPattern(organizationUUID, tenantUUID, regex, onSuccess, onError) {
    RESTClient.put(
      `/dot11/monitoring/networks/organization/${organizationUUID}/tenant/${tenantUUID}/approve`,
      {regex: regex},
      onSuccess, onError
    )
  }

  approveKnownNetwork(uuid, organizationUUID, tenantUUID, onSuccess, onError = undefined) {
    RESTClient.put(
        `/dot11/monitoring/networks/organization/${organizationUUID}/tenant/${tenantUUID}/show/${uuid}/approve`,
        {},
        onSuccess,
        onError
    )
  }

  revokeKnownNetwork(uuid, organizationUUID, tenantUUID, onSuccess) {
    RESTClient.put(
        `/dot11/monitoring/networks/organization/${organizationUUID}/tenant/${tenantUUID}/show/${uuid}/revoke`,
        {},
        onSuccess
    )
  }

  ignoreKnownNetwork(uuid, organizationUUID, tenantUUID, onSuccess, onError = undefined) {
    RESTClient.put(
        `/dot11/monitoring/networks/organization/${organizationUUID}/tenant/${tenantUUID}/show/${uuid}/ignore`,
        {},
        onSuccess,
        onError
    )
  }

  unignoreKnownNetwork(uuid, organizationUUID, tenantUUID, onSuccess) {
    RESTClient.put(
        `/dot11/monitoring/networks/organization/${organizationUUID}/tenant/${tenantUUID}/show/${uuid}/unignore`,
        {},
        onSuccess
    )
  }

  findAllHiddenAccessPoints(organizationUUID, tenantUUID, orderColumn, orderDirection, limit, offset, setAccessPoints, signal = undefined) {
    RESTClient.get(
        `/dot11/monitoring/hiddenaccesspoints/organization/${organizationUUID}/tenant/${tenantUUID}`,
        {limit: limit, offset: offset, order_column: orderColumn, order_direction: orderDirection},
        (response) => setAccessPoints(response.data),
        undefined,
        signal
    )
  }

  applyToHiddenAccessPoints(action, uuids, organizationUUID, tenantUUID, onSuccess, onError = undefined) {
    RESTClient.put(
        `/dot11/monitoring/hiddenaccesspoints/organization/${organizationUUID}/tenant/${tenantUUID}/many/${action}`,
        {uuids: uuids},
        (response) => onSuccess(response.data),
        onError
    )
  }

  approveAllHiddenAccessPoints(organizationUUID, tenantUUID, onSuccess) {
    RESTClient.put(
        `/dot11/monitoring/hiddenaccesspoints/organization/${organizationUUID}/tenant/${tenantUUID}/approve`,
        {},
        (response) => onSuccess(response.data)
    )
  }

  deleteAllHiddenAccessPoints(organizationUUID, tenantUUID, onSuccess) {
    RESTClient.delete(
        `/dot11/monitoring/hiddenaccesspoints/organization/${organizationUUID}/tenant/${tenantUUID}`,
        (response) => onSuccess(response.data)
    )
  }

  getMonitoredClientsConfiguration(ssidUUID, setConfiguration) {
    RESTClient.get(`/dot11/monitoring/ssids/show/${ssidUUID}/configuration/clients`, {},
        (response) => { setConfiguration(response.data); })
  }

  updateMonitoredClientsConfiguration(newConfig, ssidUUID, successCallback, errorCallback) {
    RESTClient.put(`/dot11/monitoring/ssids/show/${ssidUUID}/configuration/clients`,
        { change: newConfig }, successCallback, errorCallback)
  }

  findMonitoredClients(ssidUUID, limit, offset, setClients) {
    RESTClient.get(`/dot11/monitoring/ssids/show/${ssidUUID}/clients`, {limit: limit, offset: offset},
        (response) => { setClients(response.data); })
  }

  approveMonitoredClient(ssidUUID, clientUUID, onSuccess, onError = undefined) {
    RESTClient.put(`/dot11/monitoring/ssids/show/${ssidUUID}/clients/show/${clientUUID}/approve`, {}, onSuccess, onError)
  }

  revokedMonitoredClient(ssidUUID, clientUUID, onSuccess) {
    RESTClient.put(`/dot11/monitoring/ssids/show/${ssidUUID}/clients/show/${clientUUID}/revoke`, {}, onSuccess)
  }

  ignoreMonitoredClient(ssidUUID, clientUUID, onSuccess, onError = undefined) {
    RESTClient.put(`/dot11/monitoring/ssids/show/${ssidUUID}/clients/show/${clientUUID}/ignore`, {}, onSuccess, onError)
  }

  unignoreMonitoredClient(ssidUUID, clientUUID, onSuccess) {
    RESTClient.put(`/dot11/monitoring/ssids/show/${ssidUUID}/clients/show/${clientUUID}/unignore`, {}, onSuccess)
  }

  deleteMonitoredClient(ssidUUID, clientUUID, onSuccess) {
    RESTClient.delete(`/dot11/monitoring/ssids/show/${ssidUUID}/clients/show/${clientUUID}`, onSuccess)
  }

  // Action is one of approve, revoke, ignore, unignore, delete.
  applyToMonitoredClients(action, ssidUUID, uuids, onSuccess) {
    RESTClient.put(`/dot11/monitoring/ssids/show/${ssidUUID}/clients/many/${action}`, {uuids: uuids},
        (response) => onSuccess(response.data))
  }

  deleteAllMonitoredClients(ssidUUID, onSuccess) {
    RESTClient.delete(`/dot11/monitoring/ssids/show/${ssidUUID}/clients`, onSuccess)
  }

}

export default Dot11Service
