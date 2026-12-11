import RESTClient from '../util/RESTClient'

class BluetoothService {

  findAllDevices(setDevices, organizationId, tenantId, timeRange, filters, orderColumn, orderDirection, taps, limit, offset) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/bluetooth/devices", {
        organization_id: organizationId,
        tenant_id: tenantId,
        filters: filters,
        time_range: timeRange,
        order_column: orderColumn,
        order_direction: orderDirection,
        taps: tapsList,
        limit: limit,
        offset: offset
      }, (response) => setDevices(response.data)
    )
  }

  getDeviceCountHistogram(setHistogram, timeRange, filters, taps) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/bluetooth/devices/histogram", {
        filters: filters,
        time_range: timeRange,
        taps: tapsList,
      }, (response) => setHistogram(response.data)
    )
  }

  getDeviceManufacturersHistogram(setHistogram, timeRange, orderColumn, orderDirection, limit, offset, filters, taps) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/bluetooth/devices/manufacturers/histogram", {
        filters: filters,
        time_range: timeRange,
        taps: tapsList,
        order_column: orderColumn,
        order_direction: orderDirection,
        limit: limit,
        offset: offset
      }, (response) => setHistogram(response.data)
    )
  }

  getDeviceOuisHistogram(setHistogram, timeRange, orderColumn, orderDirection, limit, offset, filters, taps) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get("/bluetooth/devices/ouis/histogram", {
        filters: filters,
        time_range: timeRange,
        taps: tapsList,
        order_column: orderColumn,
        order_direction: orderDirection,
        limit: limit,
        offset: offset
      }, (response) => setHistogram(response.data)
    )
  }

  findOneDevice(setDevice, organizationId, tenantId, mac, taps) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get(`/bluetooth/devices/show/${mac}`, {
        organization_id: organizationId,
        tenant_id: tenantId,
        taps: tapsList
      },
        (response) => setDevice(response.data)
    )
  }

  getRssiHistogramOfDevice(setData, mac, timeRange, taps) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get(`/bluetooth/devices/show/${mac}/rssi/histogram`, { time_range: timeRange, taps: tapsList },
        (response) => setData(response.data)
    )
  }

  getRssiOfDeviceByTap(setData, mac, timeRange, taps) {
    const tapsList = Array.isArray(taps) ? taps.join(",") : (taps === "*" ? "*" : null)

    RESTClient.get(`/bluetooth/devices/show/${mac}/rssi/bytap`, { time_range: timeRange, taps: tapsList },
        (response) => setData(response.data)
    )
  }

  findDeviceLocation(mac, locationUuid, floorUuid, timeRange, setResult, setErrorMessage) {
    RESTClient.get(`/bluetooth/devices/show/${mac}/location`, { time_range: timeRange, location_uuid: locationUuid, floor_uuid: floorUuid },
        (response) => {
          setErrorMessage(null);
          setResult(response.data);
        }, (error) => {
          if (error.response && [400, 503].includes(error.response.status) && error.response.data && error.response.data.message) {
            setErrorMessage(error.response.data.message);
          } else {
            setErrorMessage("Unexpected error.");
          }
        })
  }

  findAllRules(setRules, limit, offset) {
    RESTClient.get("/bluetooth/monitoring/rules", { limit: limit, offset: offset },
      (response) => setRules(response.data)
    )
  }
}

export default BluetoothService;